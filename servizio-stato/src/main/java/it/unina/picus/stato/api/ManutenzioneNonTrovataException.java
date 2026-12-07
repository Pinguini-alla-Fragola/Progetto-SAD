package it.unina.picus.stato.api;

/** La manutenzione richiesta non esiste. */
public class ManutenzioneNonTrovataException extends RuntimeException {

    public ManutenzioneNonTrovataException() {
        super("Manutenzione non trovata");
    }
}
