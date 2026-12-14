package it.unina.picus.comunicazioni.interno.dominio;

import java.util.List;

import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.utenze.api.RecapitiAccountApi.Recapito;

/**
 * Spedisce l'avviso email di una nuova comunicazione del Banco (vedi gli adattatori in {@code interno.integrazioni}).
 * L'email contiene solo l'avviso e il link a PICUS: titolo, testo e allegati restano consultabili in PICUS dai
 * destinatari autorizzati.
 */
public interface PostaAvvisi {

    /**
     * Spedisce un lotto di avvisi con una sola connessione al server di posta e restituisce l'esito di ciascuno. Non
     * lancia errori di posta: un'email che il server rifiuta, o un server che non risponde, è l'esito
     * {@link EsitoSpedizione#NON_RIUSCITA}, da riprovare più tardi.
     *
     * @param spedizioni avvisi da spedire, ciascuno con il suo destinatario
     * @return un esito per spedizione, nello stesso ordine
     */
    List<EsitoSpedizione> spedisci(List<Spedizione> spedizioni);

    /**
     * Parametro del link dell'email con il codice del pulsante: la pagina della comunicazione lo usa per contare
     * l'apertura dall'email, poi lo toglie dall'indirizzo.
     */
    String PARAMETRO_LINK = "da-email";

    /**
     * Avviso da spedire.
     *
     * @param destinatario indirizzo e nome dell'account da avvisare
     * @param avviso avviso riservato: comunicazione, genere, data d'invio, motivo e codice decidono testo e link
     */
    record Spedizione(Recapito destinatario, AvvisoPrenotato avviso) {}

    /** Esito di un tentativo di spedizione. */
    enum EsitoSpedizione {
        /** Email accettata dal server di posta. */
        INVIATA,
        /** Nessun server di posta configurato: nessuna email è partita. */
        SIMULATA,
        /** Il server di posta ha rifiutato l'email o non ha risposto. */
        NON_RIUSCITA
    }
}
