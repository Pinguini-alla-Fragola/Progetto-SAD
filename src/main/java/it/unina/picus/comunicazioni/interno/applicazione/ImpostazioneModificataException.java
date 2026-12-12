package it.unina.picus.comunicazioni.interno.applicazione;

/** Un altro utente del Banco ha cambiato l'impostazione dopo che questo l'ha letta: nessuna modifica è registrata. */
public class ImpostazioneModificataException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    static final String MESSAGGIO = "Impostazione modificata da un altro utente: ricarica e riprova.";

    ImpostazioneModificataException() {
        super(MESSAGGIO);
    }
}
