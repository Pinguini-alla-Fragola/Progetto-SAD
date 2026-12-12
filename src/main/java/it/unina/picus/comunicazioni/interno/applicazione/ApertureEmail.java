package it.unina.picus.comunicazioni.interno.applicazione;

/**
 * Caso d'uso: il programma di posta di un destinatario chiede l'immagine di un avviso misurato (#262). La richiesta
 * non ha un'identità: vale solo il codice dell'immagine, uguale per tutte le email della campagna, che PICUS non scrive
 * nei log.
 */
public interface ApertureEmail {

    /**
     * Conta un caricamento dell'immagine di una campagna, anche ripetuto. Un codice malformato, sconosciuto, di una
     * campagna chiusa o con meno di 10 invii riusciti, o arrivato dopo 168 ore dall'ultimo invio riuscito della
     * campagna non cambia nulla.
     *
     * @param codice codice arrivato nell'indirizzo dell'immagine
     */
    void registraCaricamento(String codice);
}
