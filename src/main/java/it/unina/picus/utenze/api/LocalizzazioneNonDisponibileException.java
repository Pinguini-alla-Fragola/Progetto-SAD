package it.unina.picus.utenze.api;

/** Il servizio che converte gli indirizzi in coordinate non ha risposto: l'OPT può riprovare più tardi. */
public class LocalizzazioneNonDisponibileException extends RuntimeException {
    /**
     * Crea l'eccezione conservando la causa per i log.
     *
     * @param causa errore di rete o risposta non valida
     */
    public LocalizzazioneNonDisponibileException(Throwable causa) {
        super("Servizio di localizzazione non disponibile", causa);
    }
}
