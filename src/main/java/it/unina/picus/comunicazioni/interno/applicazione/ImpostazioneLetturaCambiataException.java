package it.unina.picus.comunicazioni.interno.applicazione;

/** Un altro utente del Banco ha cambiato l'impostazione sulla conferma di lettura dopo che il Banco l'aveva letta. */
public class ImpostazioneLetturaCambiataException extends RuntimeException {

    /** Crea l'eccezione con il messaggio mostrato al Banco. */
    public ImpostazioneLetturaCambiataException() {
        super("Impostazione della conferma di lettura modificata da un altro utente");
    }
}
