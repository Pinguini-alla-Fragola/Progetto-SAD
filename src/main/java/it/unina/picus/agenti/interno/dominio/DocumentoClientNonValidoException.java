package it.unina.picus.agenti.interno.dominio;

/** Il documento di un client non descrive un client pubblico che PICUS può accettare. */
public class DocumentoClientNonValidoException extends RuntimeException {

    /**
     * @param motivo regola non rispettata, per il log: mai il contenuto del documento
     */
    public DocumentoClientNonValidoException(String motivo) {
        super(motivo);
    }
}
