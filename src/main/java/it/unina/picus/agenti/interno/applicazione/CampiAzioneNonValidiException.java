package it.unina.picus.agenti.interno.applicazione;

/**
 * Un campo della pagina di conferma va corretto: l'azione non parte e torna in attesa, così l'utente lo corregge e
 * conferma di nuovo entro la scadenza.
 */
public class CampiAzioneNonValidiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String campo;

    /**
     * @param campo nome del campo da correggere; {@code null} se riguarda tutto il modulo
     * @param messaggio cosa correggere, da mostrare all'utente
     */
    public CampiAzioneNonValidiException(String campo, String messaggio) {
        super(messaggio);
        this.campo = campo;
    }

    /** {@return nome del campo da correggere; {@code null} se riguarda tutto il modulo} */
    public String campo() {
        return campo;
    }
}
