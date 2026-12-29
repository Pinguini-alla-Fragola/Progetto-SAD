package it.unina.picus.utenze.web;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Code dei tentativi per chiave in una finestra, per {@code LimitatoreAccessi}. Non è sincronizzata: la protegge il
 * lock del limitatore.
 */
final class ContatoriTentativi {

    static final int MAX_CHIAVI = 10_000;

    private final Duration finestra;
    private final int massimoPerCoda;
    // Chiavi che appartengono a un account.
    private final Map<String, Deque<Instant>> registrate = new HashMap<>();
    // Chiavi senza account, in ordine di accesso dalla meno recente.
    private final Map<String, Deque<Instant>> sconosciute = new LinkedHashMap<>(16, 0.75f, true);

    ContatoriTentativi(Duration finestra, int massimoPerCoda) {
        this.finestra = finestra;
        this.massimoPerCoda = massimoPerCoda;
    }

    /**
     * Coda dei tentativi della chiave nella finestra, creata se manca. Una chiave che nel frattempo ha ottenuto
     * un account passa tra le registrate con i tentativi che aveva.
     */
    Deque<Instant> coda(String chiave, boolean registrata, Instant ora) {
        Instant limite = ora.minus(finestra);
        Deque<Instant> d = registrate.get(chiave);
        if (d == null) {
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
        }
        while (!d.isEmpty() && d.peekFirst().isBefore(limite)) {
            d.removeFirst();
        }
        return d;
    }

    void registra(Deque<Instant> d, Instant ora) {
        d.addLast(ora);
        if (d.size() > massimoPerCoda) {
            d.removeFirst();
        }
    }

    /**
     * Prima di aggiungere una chiave a una mappa piena toglie quelle scadute; tra le sconosciute, se non basta,
     * anche la meno recente. Le registrate con tentativi nella finestra restano tutte.
     */
    private static void liberaSpazio(Map<String, Deque<Instant>> mappa, boolean registrata, Instant limite) {
        if (mappa.size() < MAX_CHIAVI) {
            return;
        }
        // una coda resta vuota se l'altro contatore ha rifiutato il tentativo
        mappa.values().removeIf(q -> q.isEmpty() || q.peekLast().isBefore(limite));
        if (!registrata && mappa.size() >= MAX_CHIAVI) {
            Iterator<Deque<Instant>> menoRecente = mappa.values().iterator();
            menoRecente.next();
            menoRecente.remove();
        }
    }

    void rimuovi(String chiave) {
        registrate.remove(chiave);
        sconosciute.remove(chiave);
    }

    int numero() {
        return registrate.size() + sconosciute.size();
    }

    void svuota() {
        registrate.clear();
        sconosciute.clear();
    }
}
