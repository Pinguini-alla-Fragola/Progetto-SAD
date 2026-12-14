package it.unina.picus.utenze.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Deque;
import java.util.Locale;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Limita i tentativi di accesso. Il blocco stretto vale per la coppia (email, origine): dopo {@value #MAX_FALLIMENTI}
 * tentativi falliti in {@code FINESTRA} il tentativo successivo dalla stessa origine, se arriva entro {@code ATTESA}
 * dall'ultimo, è rifiutato. Chi conosce l'email di un account non può quindi tenerne bloccato il login da un'altra
 * origine. Sull'email sola vale una soglia larga, {@value #SOGLIA_LARGA} tentativi in {@code FINESTRA_LARGA}: oltre,
 * i tentativi da tutte le origini rallentano con un'attesa breve e crescente, fino a {@code ATTESA_LARGA_MASSIMA},
 * contro chi prova la stessa email da molti indirizzi.
 *
 * <p>La chiave è l'email digitata, esista o no l'account: così il messaggio di attesa non permette di
 * scoprire quali account esistono. Ogni tentativo viene registrato <em>prima</em> della verifica
 * (e cancellato se riesce), così richieste parallele non aggirano il limite. Lo stato è in memoria
 * (MVP a istanza singola): per più istanze va spostato in uno store condiviso.</p>
 *
 * <p>Chi chiama dice se l'email appartiene a un account. I contatori delle email registrate sono esatti: non si
 * dimenticano mai finché hanno tentativi nella finestra, così il criterio della #25 vale per ogni account anche
 * sotto un'ondata di indirizzi inventati. Sono limitati dal numero degli account, e le coppie di un account dalla
 * soglia larga, che ferma chi cambia origine a ogni tentativo; quelli fuori dalla finestra si liberano quando ne
 * superano {@value #MAX_CHIAVI}. Le email che non appartengono a un account restano invece al massimo
 * {@value #MAX_CHIAVI}: a mappa piena si dimenticano prima le scadute, poi la meno usata di recente, e una chiave
 * nuova è sempre ammessa, perché nessuna ondata deve bloccare il login di tutti. Dimenticare il contatore di
 * un'email senza account non protegge meno nessun account; chi prova molte email dallo stesso indirizzo è fermato
 * prima, dal limite per IP ({@link LimitatoreIngressiFilter}).</p>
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
    static final int SOGLIA_LARGA = 50;
    static final Duration FINESTRA_LARGA = Duration.ofHours(1);
    static final Duration ATTESA_LARGA_MASSIMA = Duration.ofSeconds(30);
    static final int MAX_CHIAVI = 10_000;
    private static final int LUNGHEZZA_MAX_CHIAVE = 254;
    // Oltre la soglia larga bastano gli ultimi tentativi per l'attesa: la coda di un'email resta corta.
    private static final int MAX_TENTATIVI_LARGHI = SOGLIA_LARGA + 6;

    private final Clock clock;
    private final ContatoriTentativi stretti = new ContatoriTentativi(FINESTRA, Integer.MAX_VALUE);
    private final ContatoriTentativi larghi = new ContatoriTentativi(FINESTRA_LARGA, MAX_TENTATIVI_LARGHI);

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
     * Blocco stretto su una sola chiave, senza origine: lo usa lo sblocco delle impostazioni, dove la chiave è
     * l'account del Banco già autenticato.
     *
     * @param chiave email normalizzata con {@link #chiave(String)}, o identificativo dell'account
     * @param registrata se la chiave appartiene a un account, in qualsiasi stato
     * @return false se il tentativo va rifiutato; altrimenti lo registra e lo ammette
     */
    synchronized boolean ammetti(String chiave, boolean registrata) {
        Instant ora = clock.instant();
        Deque<Instant> d = stretti.coda(chiave, registrata, ora);
        if (bloccata(d, ora)) {
            return false;
        }
        d.addLast(ora);
        return true;
    }

    /**
     * Tentativo di accesso con password: blocco stretto per (email, origine) e soglia larga per l'email.
     *
     * @param chiave email normalizzata con {@link #chiave(String)}
     * @param origine indirizzo da cui arriva la richiesta
     * @param registrata se l'email appartiene a un account, in qualsiasi stato
     * @return false se il tentativo va rifiutato; altrimenti lo registra e lo ammette
     */
    synchronized boolean ammettiDa(String chiave, String origine, boolean registrata) {
        Instant ora = clock.instant();
        Deque<Instant> perEmail = larghi.coda(chiave, registrata, ora);
        // prima la soglia larga: limita anche quante coppie nuove può aprire chi cambia origine
        if (rallentata(perEmail, ora)) {
            return false;
        }
        Deque<Instant> perOrigine = stretti.coda(coppia(chiave, origine), registrata, ora);
        if (bloccata(perOrigine, ora)) {
            return false;
        }
        perOrigine.addLast(ora);
        larghi.registra(perEmail, ora);
        return true;
    }

    private static boolean bloccata(Deque<Instant> d, Instant ora) {
        return d.size() >= MAX_FALLIMENTI && ora.isBefore(d.peekLast().plus(ATTESA));
    }

    /** Oltre la soglia larga l'attesa raddoppia a ogni tentativo, da un secondo fino al massimo. */
    private static boolean rallentata(Deque<Instant> d, Instant ora) {
        int oltre = d.size() - SOGLIA_LARGA;
        if (oltre < 0) {
            return false;
        }
        Duration attesa = Duration.ofSeconds(1L << Math.min(oltre, 5));
        if (attesa.compareTo(ATTESA_LARGA_MASSIMA) > 0) {
            attesa = ATTESA_LARGA_MASSIMA;
        }
        return ora.isBefore(d.peekLast().plus(attesa));
    }

    // L'origine è un indirizzo IP e non contiene '|': la coppia non si confonde con un'altra.
    private static String coppia(String chiave, String origine) {
        return (origine == null ? "" : origine) + '|' + chiave;
    }

    /** Accesso riuscito: i tentativi precedenti non contano più. */
    synchronized void azzera(String chiave) {
        stretti.rimuovi(chiave);
    }

    /** Accesso con password riuscito: azzera la coppia dell'origine e la soglia larga dell'email. */
    synchronized void azzeraDa(String chiave, String origine) {
        stretti.rimuovi(coppia(chiave, origine));
        larghi.rimuovi(chiave);
    }

    /** Solo per i test. */
    synchronized int numeroChiavi() {
        return stretti.numero() + larghi.numero();
    }

    /** Solo per i test. */
    synchronized void azzeraTutto() {
        stretti.svuota();
        larghi.svuota();
    }
}
