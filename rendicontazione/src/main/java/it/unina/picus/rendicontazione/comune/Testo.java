package it.unina.picus.rendicontazione.comune;

/**
 * Controllo dei caratteri di controllo nei testi inseriti dagli utenti, con una sola politica per tutti i moduli.
 *
 * <p>Il carattere nullo e gli altri caratteri di controllo non servono in un campo di testo e il database non li
 * accetta: chi valida un campo li rifiuta qui, così da indicare il campo da correggere invece di far fallire il
 * salvataggio. I testi lunghi, come una descrizione o il corpo di un messaggio, ammettono a capo e tabulazioni.
 *
 * <p>Lo stesso vale per un surrogato UTF-16 senza la sua metà, come U+D800 da solo: non è un carattere e
 * PostgreSQL lo salverebbe come {@code ?}, diverso da quanto confermato (#207). Le coppie complete, come quelle
 * delle emoji, restano ammesse.
 */
public final class Testo {

    /** Dice se un campo ammette i caratteri che servono a impaginare il testo: a capo e tabulazioni. */
    public enum Impaginazione {
        /** Nessun carattere di controllo: nomi, codici, oggetti, filtri di ricerca. */
        VIETATA,
        /** Ammessi solo {@code \n}, {@code \r} e {@code \t}: descrizioni e testi lunghi. */
        AMMESSA
    }

    private Testo() {
    }

    /**
     * Lunghezza in caratteri Unicode, come la conta l'utente e la colonna {@code varchar} di PostgreSQL: un'emoji vale
     * uno, non le due unità UTF-16 di {@link String#length()}.
     *
     * @param testo testo da misurare
     * @return numero di caratteri Unicode
     */
    public static int lunghezza(String testo) {
        return testo.codePointCount(0, testo.length());
    }

    /**
     * Cerca nel testo un carattere di controllo che il campo non ammette, o un surrogato spaiato.
     *
     * @param testo testo da controllare; {@code null} non contiene nulla
     * @param impaginazione se a capo e tabulazioni sono ammessi
     * @return {@code true} se il testo contiene almeno un carattere di controllo non ammesso o un surrogato spaiato
     */
    public static boolean contieneCaratteriDiControllo(String testo, Impaginazione impaginazione) {
        return testo != null && testo.codePoints().anyMatch(carattere -> nonAmmesso(carattere, impaginazione));
    }

    private static boolean nonAmmesso(int carattere, Impaginazione impaginazione) {
        // codePoints() unisce le coppie complete: un surrogato che resta da solo è spaiato.
        if (Character.getType(carattere) == Character.SURROGATE) {
            return true;
        }
        return Character.isISOControl(carattere)
                && !(impaginazione == Impaginazione.AMMESSA
                        && (carattere == '\n' || carattere == '\r' || carattere == '\t'));
    }
}
