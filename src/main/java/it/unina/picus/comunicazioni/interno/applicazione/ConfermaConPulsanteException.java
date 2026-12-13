package it.unina.picus.comunicazioni.interno.applicazione;

/**
 * La pagina ha chiesto la conferma all'apertura, ma nel frattempo il Banco ha scelto il pulsante: il riscontro resta
 * in attesa e la pagina, riconosciuto il codice, si ricarica e mostra «Confermo la lettura».
 */
public final class ConfermaConPulsanteException extends RuntimeException {

    /** Codice del 409 che il browser riconosce per ricaricare la pagina. */
    public static final String CODICE = "CONFERMA_CON_PULSANTE";

    /** Testo mostrato se la pagina non si ricarica da sola. */
    public static final String MESSAGGIO = "Il Banco ora chiede di confermare la lettura con il pulsante: "
            + "aggiorna la pagina.";

    private static final long serialVersionUID = 1L;

    /** Crea l'eccezione con il messaggio per chi legge. */
    public ConfermaConPulsanteException() {
        super(MESSAGGIO);
    }
}
