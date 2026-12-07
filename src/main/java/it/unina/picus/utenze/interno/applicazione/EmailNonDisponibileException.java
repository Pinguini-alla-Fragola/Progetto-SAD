package it.unina.picus.utenze.interno.applicazione;

/** Il nuovo indirizzo appartiene già a un altro account, attivo, in attesa o revocato. */
public class EmailNonDisponibileException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * @param messaggio motivo da mostrare al Banco, senza l'indirizzo
     */
    public EmailNonDisponibileException(String messaggio) {
        super(messaggio, null, false, false);
    }
}
