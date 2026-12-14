package it.unina.picus.richieste.api;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;

import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettaglioContatto;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Letture dei contatti di disponibilità per gli altri moduli, con gli stessi controlli delle pagine: l'erogatore
 * legge i contatti indirizzati a sé, il Banco i contatti di una richiesta.
 */
public interface ConsultazioneContattiApi {

    /**
     * Consulta più contatti in una sola lettura: quelli indirizzati ad altri account o inesistenti sono omessi.
     *
     * @param attore identità verificata della OPT o dell'operatore destinatario
     * @param contattoIds identificativi dei contatti
     * @return dettagli consultabili, nell'ordine degli identificativi richiesti
     * @throws SecurityException se l'attore non è un erogatore
     */
    List<DettaglioContatto> consultaContatti(IdentitaAutenticata attore, Collection<UUID> contattoIds);

    /**
     * Elenca per il Banco i contatti della richiesta e i rispettivi esiti.
     *
     * @param attore identità verificata del Banco
     * @param richiestaId identificativo della richiesta
     * @return contatti in ordine di invio, eventualmente nessuno
     * @throws SecurityException se l'attore non è il Banco
     * @throws java.util.NoSuchElementException se la richiesta non esiste
     */
    List<ContattoDisponibilita> elencoContatti(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * Elenca i contatti dell'erogatore senza dipendere dalla conservazione delle notifiche.
     *
     * @param attore erogatore autenticato
     * @param tutte include risposte e ritiri dal più recente, altrimenti solo i rispondibili dal più vecchio
     * @param pagina porzione dello storico da consultare
     * @return pagina e totale dei contatti corrispondenti
     */
    Pagina<DettaglioContatto> ricevuti(IdentitaAutenticata attore, boolean tutte, Paginazione pagina);
}
