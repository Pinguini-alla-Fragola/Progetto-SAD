package it.unina.picus.comunicazioni.interno.dominio;

/**
 * Stato dell'avviso email che segnala a un destinatario l'arrivo di una comunicazione del Banco (#261). È separato
 * dalla notifica in app e dal riscontro: un avviso non riuscito non toglie la comunicazione al destinatario, e un
 * avviso inviato non vale come conferma di ricezione.
 */
public enum StatoAvvisoEmail {
    /** Da spedire, o da riprovare dopo un errore del server di posta. */
    IN_CODA,
    /** Accettato dal server di posta. */
    INVIATO,
    /** Nessun server di posta configurato, come nella demo: l'avviso risulta trattato ma nessuna email è partita. */
    SIMULATO,
    /** Tentativi automatici esauriti: il Banco può rimetterlo in coda. */
    NON_RIUSCITO,
    /** L'account non era più attivo al momento della spedizione: l'avviso non parte e non si ripete. */
    DESTINATARIO_NON_ATTIVO
}
