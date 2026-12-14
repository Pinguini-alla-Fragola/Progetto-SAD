package it.unina.picus.agenti.interno.applicazione;

import java.util.LinkedHashMap;

/** Copie locali con espulsione del dato usato meno di recente. Nessuna lettura esterna avviene sotto lock. */
final class CacheLimitata<V> {
    private final LinkedHashMap<String, V> valori = new LinkedHashMap<>(16, 0.75f, true);
    private final int massimo;

    CacheLimitata(int massimo) {
        this.massimo = massimo;
    }

    synchronized V get(String id) {
        return valori.get(id);
    }

    synchronized void put(String id, V valore) {
        valori.put(id, valore);
        if (valori.size() > massimo) {
            valori.pollFirstEntry();
        }
    }

    synchronized void remove(String id) {
        valori.remove(id);
    }
}
