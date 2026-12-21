package it.unina.picus.agenti.interno.dominio;

/**
 * Il documento di un client non si è potuto leggere: rete, attesa scaduta o errore del sito. Non dice nulla sulla sua
 * validità, quindi chi ne ha una copia letta da poco può continuare a usarla.
 */
public class DocumentoClientNonLeggibileException extends DocumentoClientNonValidoException {

    /**
     * @param motivo cosa ha impedito la lettura, per il log: mai il contenuto della risposta
     */
    public DocumentoClientNonLeggibileException(String motivo) {
        super(motivo);
    }
}
