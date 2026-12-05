package it.unina.picus.monitoraggio.api;

/** Dato inviato dall'utente non valido. Il messaggio è scritto per l'utente e arriva al client. */
public class DatiMonitoraggioNonValidiException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea l'errore con il messaggio da mostrare all'utente.
     *
     * @param messaggio motivo leggibile, privo dei dati ricevuti
     */
    public DatiMonitoraggioNonValidiException(String messaggio) {
        super(messaggio);
    }
}
