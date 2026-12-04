package it.unina.picus.utenze.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Limita i tentativi di accesso per email: dopo {@value #MAX_FALLIMENTI} tentativi falliti in
 * {@code FINESTRA} il tentativo successivo, se arriva entro {@code ATTESA} dall'ultimo, è rifiutato.
 *
 * <p>La chiave è l'email digitata, esista o no l'account: così il messaggio di attesa non permette di
 * scoprire quali account esistono. Ogni tentativo viene registrato <em>prima</em> della verifica
 * (e cancellato se riesce), così richieste parallele non aggirano il limite. Lo stato è in memoria
 * (MVP a istanza singola): per più istanze va spostato in uno store condiviso.</p>
 *
 * <p>Chi chiama dice se l'email appartiene a un account. I contatori delle email registrate sono esatti: non si
 * dimenticano mai finché hanno tentativi nella finestra, così il criterio della #25 vale per ogni account anche
 * sotto un'ondata di indirizzi inventati. Sono limitati dal numero degli account; quelli fuori dalla finestra si
 * liberano quando ne superano {@value #MAX_CHIAVI}. Le email che non appartengono a un account restano invece al
 * massimo {@value #MAX_CHIAVI}: a mappa piena si dimenticano prima le scadute, poi la meno usata di recente, e
 * un'email nuova è sempre ammessa, perché nessuna ondata deve bloccare il login di tutti. Dimenticare il
 * contatore di un'email senza account non protegge meno nessun account; chi prova molte email dallo stesso
 * indirizzo è fermato prima, dal limite per IP ({@link LimitatoreIngressiFilter}).</p>
 *
 * <p>Conteggio, pulizia e rimozione avvengono sotto un unico lock: una pulizia non può togliere la
 * coda di una chiave mentre un tentativo sta per registrarvisi. La verifica BCrypt avviene
 * fuori dal lock.</p>
 */
@Component
class LimitatoreAccessi {

    static final int MAX_FALLIMENTI = 5;
    static final Duration FINESTRA = Duration.ofMinutes(5);
    static final Duration ATTESA = Duration.ofSeconds(60);
    static final int MAX_CHIAVI = 10_000;
    private static final int LUNGHEZZA_MAX_CHIAVE = 254;

    private final Clock clock;
    // Email che appartengono a un account; protetta da this.
    private final Map<String, Deque<Instant>> registrate = new HashMap<>();
    // Email senza account, in ordine di accesso dalla meno recente; protetta da this.
    private final Map<String, Deque<Instant>> sconosciute = new LinkedHashMap<>(16, 0.75f, true);

    @Autowired
    LimitatoreAccessi(ObjectProvider<Clock> clock) {
        this(clock.getIfAvailable(Clock::systemUTC));
    }

    LimitatoreAccessi(Clock clock) {
        this.clock = clock;
    }

    static String chiave(String email) {
        String e = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
        return e.length() > LUNGHEZZA_MAX_CHIAVE ? e.substring(0, LUNGHEZZA_MAX_CHIAVE) : e;
    }

    /**
     * @param chiave email normalizzata con {@link #chiave(String)}
     * @param registrata se l'email appartiene a un account, in qualsiasi stato
     * @return false se il tentativo va rifiutato; altrimenti lo registra e lo ammette
     */
    synchronized boolean ammetti(String chiave, boolean registrata) {
        Instant ora = clock.instant();
        Instant limite = ora.minus(FINESTRA);
        Deque<Instant> d = coda(chiave, registrata, limite);
        while (!d.isEmpty() && d.peekFirst().isBefore(limite)) {
            d.removeFirst();
        }
        if (d.size() >= MAX_FALLIMENTI && ora.isBefore(d.peekLast().plus(ATTESA))) {
            return false;
        }
        d.addLast(ora);
        return true;
    }

    /**
     * Coda dei tentativi della chiave, creata se manca. Un'email che nel frattempo ha ottenuto un account passa tra
     * le registrate con i tentativi che aveva.
     */
    private Deque<Instant> coda(String chiave, boolean registrata, Instant limite) {
        Deque<Instant> d = registrate.get(chiave);
        if (d != null) {
            return d;
        }
        d = registrata ? sconosciute.remove(chiave) : sconosciute.get(chiave);
        if (d == null) {
            d = new ArrayDeque<>();
            liberaSpazio(registrata ? registrate : sconosciute, registrata, limite);
        }
        if (registrata) {
            registrate.put(chiave, d);
        } else if (!sconosciute.containsKey(chiave)) {
            sconosciute.put(chiave, d);
        }
        return d;
    }

    /**
     * Prima di aggiungere una chiave a una mappa piena toglie quelle scadute; tra le sconosciute, se non basta,
     * anche la meno recente. Le registrate con tentativi nella finestra restano tutte.
     */
    private static void liberaSpazio(Map<String, Deque<Instant>> mappa, boolean registrata, Instant limite) {
        if (mappa.size() < MAX_CHIAVI) {
            return;
        }
        // ogni coda memorizzata contiene almeno un tentativo
        mappa.values().removeIf(q -> q.peekLast().isBefore(limite));
        if (!registrata && mappa.size() >= MAX_CHIAVI) {
            Iterator<Deque<Instant>> menoRecente = mappa.values().iterator();
            menoRecente.next();
            menoRecente.remove();
        }
    }

    /** Accesso riuscito: i tentativi precedenti non contano più. */
    synchronized void azzera(String chiave) {
        registrate.remove(chiave);
        sconosciute.remove(chiave);
    }

    /** Solo per i test. */
    synchronized int numeroChiavi() {
        return registrate.size() + sconosciute.size();
    }

    /** Solo per i test. */
    synchronized void azzeraTutto() {
        registrate.clear();
        sconosciute.clear();
    }
}
