package it.unina.picus.stato.api;

/** L'incidente richiesto non esiste. */
public class IncidenteNonTrovatoException extends RuntimeException {

    public IncidenteNonTrovatoException() {
        super("Incidente non trovato");
    }
}
