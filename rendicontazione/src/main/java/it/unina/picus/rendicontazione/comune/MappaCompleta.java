package it.unina.picus.rendicontazione.comune;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Mappa con un valore per ogni costante di un enum, al posto di posizioni legate a {@code ordinal()}: aggiungere una
 * costante senza il suo valore fa fallire il caricamento della classe che dichiara la mappa, non il risultato.
 */
public final class MappaCompleta {

    private MappaCompleta() {
    }

    /**
     * @param <E> enum delle chiavi
     * @param <V> tipo dei valori
     * @param tipo classe dell'enum
     * @param valori un valore per ogni costante
     * @return copia non modificabile, nell'ordine delle costanti
     * @throws IllegalStateException se manca il valore di qualche costante
     */
    public static <E extends Enum<E>, V> Map<E, V> di(Class<E> tipo, Map<E, V> valori) {
        Set<E> mancanti = EnumSet.allOf(tipo);
        mancanti.removeAll(valori.keySet());
        if (!mancanti.isEmpty()) {
            throw new IllegalStateException("Valori mancanti per " + tipo.getSimpleName() + ": " + mancanti);
        }
        return Collections.unmodifiableMap(new EnumMap<>(valori));
    }
}
