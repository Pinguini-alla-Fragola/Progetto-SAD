package it.unina.picus.comunicazioni.interno.dominio;

/**
 * Da dove arriva la conferma di lettura di un destinatario: la pagina che la chiede da sola appena si apre, se il
 * Banco ha scelto la conferma all'apertura, oppure il pulsante «Confermo la lettura» premuto da chi legge.
 */
public enum OrigineConferma {

    /** La pagina aperta con la conferma all'apertura, compreso il suo «Riprova». */
    APERTURA,

    /** Il pulsante «Confermo la lettura», premuto da chi legge. */
    PULSANTE
}
