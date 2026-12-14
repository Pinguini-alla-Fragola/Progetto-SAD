package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.List;
import java.util.UUID;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.Riscontro;
import it.unina.picus.comunicazioni.interno.dominio.ComunicazioneSalvata;
import it.unina.picus.comunicazioni.interno.dominio.FileSalvato;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.ParametriElencoNonValidiException;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Caso d'uso: consultare le comunicazioni. Il Banco vede tutte quelle inviate; OPT e Operatori solo quelle
 * ricevute. Testo e allegati restano riservati ai destinatari registrati e al Banco.
 */
public interface ConsultazioneComunicazioni {

    /**
     * Restituisce una pagina delle comunicazioni inviate, con ricerca e filtri su tutto lo storico.
     *
     * @param attore l'utente che fa la richiesta
     * @param richiesta ricerca e pagina chieste
     * @return la pagina, dalla più recente
     * @throws SecurityException se chi fa la richiesta non è il Banco
     * @throws ParametriElencoNonValidiException se un valore della ricerca non è ammesso
     */
    Pagina<ComunicazioneSalvata> inviate(IdentitaAutenticata attore, RichiestaElenco richiesta);

    /**
     * Restituisce una pagina delle comunicazioni ricevute dall'account della sessione, con ricerca e filtri su
     * tutto lo storico.
     *
     * @param attore l'utente che fa la richiesta
     * @param richiesta ricerca e pagina chieste
     * @return la pagina, dalla più recente
     * @throws SecurityException se chi fa la richiesta non può ricevere comunicazioni
     * @throws ParametriElencoNonValidiException se un valore della ricerca non è ammesso
     */
    Pagina<ComunicazioneSalvata> ricevute(IdentitaAutenticata attore, RichiestaElenco richiesta);

    /**
     * Apre una comunicazione.
     *
     * @param attore l'utente che fa la richiesta
     * @param comunicazioneId comunicazione da aprire
     * @return la comunicazione
     * @throws SecurityException se chi fa la richiesta non è il Banco né un destinatario
     * @throws RisorsaComunicazioniNonTrovataException se la comunicazione non esiste
     */
    ComunicazioneSalvata consulta(IdentitaAutenticata attore, UUID comunicazioneId);

    /**
     * Mostra al Banco il primo riscontro o l'attesa di ogni destinatario registrato all'invio.
     *
     * @param attore identità verificata della sessione
     * @param comunicazioneId identificativo della comunicazione inviata
     * @return destinatari ordinati per nome, con il comune e l'eventuale istante di conferma
     * @throws SecurityException se l'attore non è il Banco
     * @throws RisorsaComunicazioniNonTrovataException se la comunicazione non esiste
     */
    List<Riscontro> elencoRiscontri(IdentitaAutenticata attore, UUID comunicazioneId);

    /** Verifica il permesso di lettura senza materializzare il contenuto dell'allegato. */
    void verificaAccessoAllegato(IdentitaAutenticata attore, UUID allegatoId);

    /**
     * Scarica un allegato, con gli stessi permessi della comunicazione a cui appartiene.
     *
     * @param attore l'utente che fa la richiesta
     * @param allegatoId allegato da scaricare
     * @return il file
     * @throws SecurityException se chi fa la richiesta non è il Banco né un destinatario
     * @throws RisorsaComunicazioniNonTrovataException se l'allegato non esiste
     */
    FileSalvato scarica(IdentitaAutenticata attore, UUID allegatoId);
}
