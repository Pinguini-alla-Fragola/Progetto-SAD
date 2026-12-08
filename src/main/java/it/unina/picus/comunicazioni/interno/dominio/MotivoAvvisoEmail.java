package it.unina.picus.comunicazioni.interno.dominio;

/** Perché un avviso email è in coda: decide oggetto e testo dell'email. */
public enum MotivoAvvisoEmail {
    /** Prima email della comunicazione. */
    INVIO,
    /** Email rimessa in coda dal «Promemoria a chi non ha letto», per chi non ha ancora confermato la lettura. */
    SOLLECITO
}
