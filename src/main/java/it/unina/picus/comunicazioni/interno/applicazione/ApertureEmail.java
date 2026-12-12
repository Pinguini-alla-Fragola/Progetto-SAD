package it.unina.picus.comunicazioni.interno.applicazione;

/**
 * Caso d'uso: il programma di posta di un destinatario chiede l'immagine di un avviso misurato (#262). La richiesta
 * non ha un'identità: vale solo il codice dell'immagine, che PICUS non scrive nei log.
 */
public interface ApertureEmail {

    /**
     * Registra la prima richiesta valida dell'immagine di un invio. Un codice malformato, sconosciuto, revocato o
     * arrivato dopo 168 ore dall'invio non cambia nulla, e neppure le richieste dopo la prima.
     *
     * @param codice codice arrivato nell'indirizzo dell'immagine
     */
    void registraCaricamento(String codice);
}
