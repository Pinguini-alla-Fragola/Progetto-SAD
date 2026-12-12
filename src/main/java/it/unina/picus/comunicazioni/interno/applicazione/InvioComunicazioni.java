package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.List;

import it.unina.picus.comunicazioni.interno.dominio.TestoComunicazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/** Caso d'uso: il Banco invia una comunicazione a tutte le OPT, a tutti gli operatori o a un gruppo, anche misto. */
public interface InvioComunicazioni {

    /**
     * Controlla la comunicazione, individua gli account destinatari e la registra insieme a loro e agli allegati.
     *
     * @param attore l'utente che fa la richiesta, ricavato dal server dalla sessione
     * @param comando i campi compilati dal Banco
     * @return l'esito dell'invio
     * @throws DatiComunicazioneNonValidiException se un campo non è valido o non c'è nessun destinatario
     * @throws SecurityException se chi fa la richiesta non è il Banco
     */
    ComunicazioneInviata invia(IdentitaAutenticata attore, ComandoInvioComunicazione comando);

    /**
     * Rende il testo di una comunicazione come lo leggeranno i destinatari, senza salvare niente: lo ripulisce e lo
     * controlla come l'invio, così l'anteprima e la comunicazione inviata coincidono.
     *
     * @param attore l'utente che fa la richiesta, ricavato dal server dalla sessione
     * @param contenuto il testo scritto nel modulo
     * @return l'HTML del testo e i collegamenti che resteranno testo
     * @throws DatiComunicazioneNonValidiException se l'invio rifiuterebbe il testo: vuoto, troppo lungo, con caratteri
     *         non ammessi o che formattato non mostra niente
     * @throws SecurityException se chi fa la richiesta non è il Banco
     */
    TestoComunicazione.Resa anteprima(IdentitaAutenticata attore, String contenuto);

    /**
     * Elenca gli account attivi tra cui il Banco può scegliere il gruppo, con ruolo e comune: senza tipo OPT e
     * operatori insieme, altrimenti quelli del tipo di destinatari.
     *
     * @param attore l'utente che fa la richiesta, ricavato dal server dalla sessione
     * @param destinatariTipo nome del tipo di destinatari, oppure {@code null} per tutti
     * @return gli account selezionabili, in ordine di nome
     * @throws DatiComunicazioneNonValidiException se il tipo indicato non esiste
     * @throws SecurityException se chi fa la richiesta non è il Banco
     */
    List<AccountSelezionabile> selezionabili(IdentitaAutenticata attore, String destinatariTipo);
}
