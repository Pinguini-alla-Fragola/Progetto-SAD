package it.unina.picus.comunicazioni.interno.dominio;

/**
 * L'anteprima di un allegato non si può preparare adesso: il documento non si disegna, oppure il server sta già
 * preparando altre anteprime. Il file resta sempre da scaricare.
 */
public class AnteprimaNonDisponibileException extends RuntimeException {

    /**
     * Crea l'eccezione.
     *
     * @param messaggio messaggio da mostrare, senza dati del documento
     * @param causa errore che l'ha provocata, se c'è
     */
    public AnteprimaNonDisponibileException(String messaggio, Throwable causa) {
        super(messaggio, causa);
    }
}
