package it.unina.picus.agenti.interno.applicazione;

/**
 * PICUS ha respinto un'azione confermata per un motivo che l'esecutore sa spiegare meglio della frase generica:
 * l'azione resta non riuscita con questa frase, che legge anche l'assistente.
 */
public class AzioneRespintaException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int stato;

    /**
     * @param stato stato HTTP della risposta della pagina di conferma
     * @param frase esito da mostrare, senza dati personali
     */
    public AzioneRespintaException(int stato, String frase) {
        super(frase);
        this.stato = stato;
    }

    /** {@return stato HTTP della risposta} */
    public int stato() {
        return stato;
    }
}
