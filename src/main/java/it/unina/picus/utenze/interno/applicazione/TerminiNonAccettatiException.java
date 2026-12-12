package it.unina.picus.utenze.interno.applicazione;

/** La OPT o l'operatore ha confermato l'attivazione senza accettare i Termini: l'account resta in attesa. */
public class TerminiNonAccettatiException extends RuntimeException {

    /** Messaggio per chi attiva l'account. */
    public static final String MESSAGGIO = "Per attivare l'account accetta i Termini e condizioni di PICUS.";

    public TerminiNonAccettatiException() {
        super(MESSAGGIO);
    }
}
