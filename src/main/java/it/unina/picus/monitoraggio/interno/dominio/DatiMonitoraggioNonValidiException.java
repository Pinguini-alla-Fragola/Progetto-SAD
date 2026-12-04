package it.unina.picus.monitoraggio.interno.dominio;

/** Dato inviato dall'utente non valido. Il messaggio è scritto per l'utente e arriva al client. */
public class DatiMonitoraggioNonValidiException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    public DatiMonitoraggioNonValidiException(String messaggio) {
        super(messaggio);
    }
}
