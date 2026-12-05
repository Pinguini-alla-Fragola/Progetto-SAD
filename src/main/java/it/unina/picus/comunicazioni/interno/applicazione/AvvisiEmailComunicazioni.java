package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import it.unina.picus.comunicazioni.interno.dominio.StatoAvvisoEmail;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

/**
 * Caso d'uso: il Banco controlla gli avvisi email di una comunicazione inviata e rimette in coda quelli non riusciti
 * (#261). Il canale email resta distinto dalla notifica in app e dai riscontri, che non cambiano.
 */
public interface AvvisiEmailComunicazioni {

    /**
     * Elenca lo stato dell'avviso email di ogni destinatario.
     *
     * @param attore l'utente che fa la richiesta, ricavato dal server dalla sessione
     * @param comunicazioneId comunicazione inviata
     * @return gli avvisi in ordine di nome del destinatario; nessuno per una comunicazione inviata prima degli avvisi
     * @throws SecurityException se chi fa la richiesta non è il Banco
     * @throws RisorsaComunicazioniNonTrovataException se la comunicazione non esiste
     */
    List<AvvisoEmail> elenco(IdentitaAutenticata attore, UUID comunicazioneId);

    /**
     * Rimette in coda gli avvisi non riusciti, senza creare una nuova comunicazione né toccare la notifica in app e
     * i riscontri. Gli altri avvisi restano come sono, quindi ripetere la richiesta non spedisce email in più.
     *
     * @param attore l'utente che fa la richiesta, ricavato dal server dalla sessione
     * @param comunicazioneId comunicazione inviata
     * @return quanti avvisi sono tornati in coda e lo stato aggiornato di tutti
     * @throws SecurityException se chi fa la richiesta non è il Banco
     * @throws RisorsaComunicazioniNonTrovataException se la comunicazione non esiste
     */
    RipetizioneAvvisiEmail ripeti(IdentitaAutenticata attore, UUID comunicazioneId);

    /**
     * Avviso email di un destinatario, come lo vede il Banco.
     *
     * @param destinatarioId account destinatario
     * @param nomeVisualizzato nome dell'organizzazione o dell'operatore
     * @param stato stato dell'avviso
     * @param tentativi tentativi automatici fatti nel giro corrente
     * @param aggiornatoIl istante dell'ultimo cambiamento
     */
    record AvvisoEmail(UUID destinatarioId, String nomeVisualizzato, StatoAvvisoEmail stato, int tentativi,
            Instant aggiornatoIl) {}

    /**
     * Esito della richiesta di ripetere gli avvisi non riusciti.
     *
     * @param rimessiInCoda avvisi tornati in coda, zero se non ce n'erano
     * @param avvisi stato aggiornato di tutti gli avvisi della comunicazione
     */
    record RipetizioneAvvisiEmail(int rimessiInCoda, List<AvvisoEmail> avvisi) {}
}
