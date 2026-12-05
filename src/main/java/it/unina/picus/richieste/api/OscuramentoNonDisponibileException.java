package it.unina.picus.richieste.api;

/**
 * Il riconoscimento dei dati personali nella descrizione non ha dato un esito utilizzabile: servizio non
 * raggiungibile, in timeout, in errore o con una risposta non valida. La richiesta non viene registrata e la OPT può
 * riprovare più tardi.
 *
 * <p>Il messaggio è fisso e l'eccezione non conserva la causa: i messaggi delle librerie di rete e JSON possono
 * citare parti della descrizione o della risposta.</p>
 */
public class OscuramentoNonDisponibileException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** Crea l'eccezione senza causa né traccia dello stack. */
    public OscuramentoNonDisponibileException() {
        super("Riconoscimento dei dati personali non disponibile", null, false, false);
    }
}
