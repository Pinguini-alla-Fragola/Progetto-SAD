package it.unina.picus.shared;

import java.util.Locale;

/**
 * Ricerca di una sottostringa con {@code like}, senza distinguere le maiuscole: i caratteri speciali di {@code like}
 * scritti dall'utente restano letterali.
 */
public final class RicercaTestuale {

    /** Carattere di escape da indicare nella clausola {@code like ... escape '!'}. */
    public static final char ESCAPE = '!';

    private RicercaTestuale() {
    }

    /**
     * Modello da confrontare con {@code lower(colonna) like :modello escape '!'}.
     *
     * @param testo testo da cercare, non vuoto
     * @return modello che trova il testo in qualsiasi posizione
     */
    public static String modello(String testo) {
        String letterale = testo.toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + letterale + "%";
    }
}
