package it.unina.picus.monitoraggio.interno.dominio;

/** Limiti delle versioni di categorie e delle loro voci, gli stessi dei vincoli dello schema (V26). */
public final class LimitiCategorie {

    /** Caratteri massimi della descrizione di una versione o di una voce. */
    public static final int MAX_DESCRIZIONE = 255;
    /** Caratteri massimi della definizione operativa di una voce. */
    public static final int MAX_DEFINIZIONE = 1000;

    private LimitiCategorie() {
    }

    /**
     * Indica se il testo, senza spazi iniziali e finali, è presente e non supera il limite.
     *
     * @param testo testo da controllare, anche assente
     * @param massimo caratteri massimi
     * @return vero se il testo è valido
     */
    static boolean testoValido(String testo, int massimo) {
        return testo != null && !testo.trim().isEmpty() && testo.trim().length() <= massimo;
    }
}
