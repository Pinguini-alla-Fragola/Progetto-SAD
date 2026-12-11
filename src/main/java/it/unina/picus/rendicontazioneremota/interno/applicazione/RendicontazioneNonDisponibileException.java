package it.unina.picus.rendicontazioneremota.interno.applicazione;

/** Il servizio della rendicontazione non risponde, o l'interruttore automatico lo tiene escluso per un po'. */
public class RendicontazioneNonDisponibileException extends RuntimeException {

    /** Messaggio per l'utente, uguale in ogni caso: i dettagli restano nel log. */
    public static final String MESSAGGIO = "La rendicontazione non è disponibile, riprova tra qualche minuto.";

    /** Secondi dopo cui riprovare, nell'intestazione {@code Retry-After}. */
    public static final int RIPROVA_DOPO_SECONDI = 30;

    RendicontazioneNonDisponibileException(String dettaglio, Throwable causa) {
        super(dettaglio, causa);
    }
}
