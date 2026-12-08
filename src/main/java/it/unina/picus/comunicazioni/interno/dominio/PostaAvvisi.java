package it.unina.picus.comunicazioni.interno.dominio;

import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.utenze.api.RecapitiAccountApi.Recapito;

/**
 * Spedisce l'avviso email di una nuova comunicazione del Banco (vedi gli adattatori in {@code interno.integrazioni}).
 * L'email contiene solo l'avviso e il link a PICUS: titolo, testo e allegati restano consultabili in PICUS dai
 * destinatari autorizzati.
 */
public interface PostaAvvisi {

    /**
     * Spedisce l'avviso e ne restituisce l'esito. Non lancia errori di posta: un server che rifiuta o non risponde
     * è l'esito {@link EsitoSpedizione#NON_RIUSCITA}, da riprovare più tardi.
     *
     * @param destinatario indirizzo e nome dell'account da avvisare
     * @param avviso avviso riservato: comunicazione, genere, data d'invio e motivo decidono testo e link
     * @return esito della spedizione
     */
    EsitoSpedizione spedisci(Recapito destinatario, AvvisoPrenotato avviso);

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
