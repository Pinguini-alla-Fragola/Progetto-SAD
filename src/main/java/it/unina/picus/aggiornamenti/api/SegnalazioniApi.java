package it.unina.picus.aggiornamenti.api;

import java.util.UUID;

/**
 * Segnala ai browser collegati che una risorsa è cambiata, perché la rileggano con le API che già la mostrano. Il
 * segnale porta al massimo l'identificativo della risorsa: mai nomi, stati, conteggi o testi.
 */
public interface SegnalazioniApi {

    /**
     * Segnala una modifica della transazione in corso: il segnale parte dopo il commit, e mai se la transazione si
     * annulla. Più segnali uguali nella stessa transazione ne producono uno solo.
     *
     * @param argomento cosa rileggere
     * @param risorsaId risorsa cambiata; {@code null} se il browser deve rileggere tutto l'argomento
     * @param destinatari chi può già leggere la risorsa
     * @throws IllegalStateException se non c'è una transazione attiva
     */
    void segnala(Argomento argomento, UUID risorsaId, Destinatari destinatari);

    /**
     * Segnala una modifica già salvata, fuori da una transazione: per esempio l'esito registrato da un lavoro
     * programmato dopo il proprio commit. Il segnale parte subito.
     *
     * @param argomento cosa rileggere
     * @param risorsaId risorsa cambiata; {@code null} se il browser deve rileggere tutto l'argomento
     * @param destinatari chi può già leggere la risorsa
     */
    void segnalaSalvato(Argomento argomento, UUID risorsaId, Destinatari destinatari);
}
