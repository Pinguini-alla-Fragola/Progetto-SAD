package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Caso d'uso: il Banco ricorda una comunicazione a chi non ne ha ancora confermato la lettura. La notifica torna da
 * leggere, in cima al centro notifiche, e l'avviso email torna in coda; chi ha già confermato non riceve nulla.
 */
public interface SollecitoLettura {

    /**
     * Manda il promemoria ai destinatari che non hanno ancora confermato la lettura.
     *
     * @param attore identità verificata della sessione
     * @param comunicazioneId comunicazione inviata
     * @return quanti destinatari ricevono il promemoria, zero se hanno già confermato tutti
     * @throws SecurityException se l'attore non è il Banco
     * @throws RisorsaComunicazioniNonTrovataException se la comunicazione non esiste
     */
    int sollecita(IdentitaAutenticata attore, UUID comunicazioneId);
}
