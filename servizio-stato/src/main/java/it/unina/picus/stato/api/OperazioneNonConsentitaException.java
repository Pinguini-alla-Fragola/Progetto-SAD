package it.unina.picus.stato.api;

/** L'operazione non è ammessa nello stato attuale dell'incidente. */
public class OperazioneNonConsentitaException extends IllegalStateException {

    public OperazioneNonConsentitaException(String messaggio) {
        super(messaggio);
    }
}
