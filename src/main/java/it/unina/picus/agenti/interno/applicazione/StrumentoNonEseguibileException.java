package it.unina.picus.agenti.interno.applicazione;

/**
 * Lo strumento non può rispondere per un motivo che il modello deve conoscere: argomenti non validi, risorsa non
 * trovata o non visibile, stato che non lo consente. Il messaggio torna all'assistente così com'è, quindi non contiene
 * dati personali né dettagli interni.
 */
public class StrumentoNonEseguibileException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int stato;

    /**
     * @param messaggio spiegazione per il modello
     * @param stato stato HTTP equivalente per il registro: 400 dati non validi, 404 non trovata, 409 stato
     */
    public StrumentoNonEseguibileException(String messaggio, int stato) {
        super(messaggio);
        this.stato = stato;
    }

    /**
     * @param messaggio spiegazione per il modello sugli argomenti non validi
     */
    public StrumentoNonEseguibileException(String messaggio) {
        this(messaggio, 400);
    }

    /** @return stato HTTP equivalente, per il registro */
    public int stato() {
        return stato;
    }
}
