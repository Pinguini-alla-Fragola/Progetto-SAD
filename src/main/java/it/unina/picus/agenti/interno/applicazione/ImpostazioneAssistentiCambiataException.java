package it.unina.picus.agenti.interno.applicazione;

/** Un altro utente del Banco ha cambiato l'interruttore dopo la lettura. */
public class ImpostazioneAssistentiCambiataException extends RuntimeException {

    public ImpostazioneAssistentiCambiataException() {
        super("Un altro account del Banco ha cambiato l'impostazione nel frattempo.");
    }
}
