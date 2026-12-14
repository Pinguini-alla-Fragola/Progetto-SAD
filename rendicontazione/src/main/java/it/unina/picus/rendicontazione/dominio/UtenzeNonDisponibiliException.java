package it.unina.picus.rendicontazione.dominio;

/**
 * Utenze non ha risposto in tempo, ha risposto con un errore oppure il circuito verso PICUS è aperto: il dato
 * richiesto non è disponibile adesso e la richiesta si può ripetere più tardi.
 */
public class UtenzeNonDisponibiliException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * @param messaggio motivo tecnico, per i log
     * @param causa errore della chiamata, se c'è
     */
    public UtenzeNonDisponibiliException(String messaggio, Throwable causa) {
        super(messaggio, causa);
    }
}
