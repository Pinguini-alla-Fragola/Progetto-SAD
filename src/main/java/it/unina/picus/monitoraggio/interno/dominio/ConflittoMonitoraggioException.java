package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Comando in conflitto con i dati registrati, per esempio una revisione superata o una correzione non più
 * ammessa. Il messaggio è scritto per l'utente e arriva al client.
 */
public class ConflittoMonitoraggioException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    public ConflittoMonitoraggioException(String messaggio) {
        super(messaggio);
    }

    public ConflittoMonitoraggioException(String messaggio, Throwable causa) {
        super(messaggio, causa);
    }
}
