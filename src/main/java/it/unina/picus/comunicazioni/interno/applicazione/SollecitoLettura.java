package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.List;
import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Caso d'uso: il Banco ricorda una comunicazione a chi non ne ha ancora confermato la lettura, a tutti o solo agli
 * account che sceglie, per esempio quelli di un comune. La notifica torna da leggere, in cima al centro notifiche, e
 * l'avviso email torna in coda; chi ha già confermato non riceve nulla.
 */
public interface SollecitoLettura {

    /** Campo dell'errore quando gli account scelti non si possono leggere. */
    String CAMPO_DESTINATARI = "destinatari";

    /**
     * Manda il promemoria a tutti i destinatari che non hanno ancora confermato la lettura.
     *
     * @param attore identità verificata della sessione
     * @param comunicazioneId comunicazione inviata
     * @return quanti destinatari ricevono il promemoria, zero se hanno già confermato tutti
     * @throws SecurityException se l'attore non è il Banco
     * @throws RisorsaComunicazioniNonTrovataException se la comunicazione non esiste
     */
    default int sollecita(IdentitaAutenticata attore, UUID comunicazioneId) {
        return sollecita(attore, comunicazioneId, null);
    }

    /**
     * Manda il promemoria ai destinatari scelti che non hanno ancora confermato la lettura. Gli account che non sono
     * destinatari della comunicazione, o che hanno già confermato, non ricevono nulla; chi ha ricevuto un promemoria
     * della stessa comunicazione nelle ultime 24 ore non ne riceve un altro.
     *
     * @param attore identità verificata della sessione
     * @param comunicazioneId comunicazione inviata
     * @param destinatari identificativi degli account scelti dal Banco, al massimo
     *     {@value it.unina.picus.comunicazioni.interno.dominio.RegolaDestinatari#MASSIMO_GRUPPO}; {@code null} per
     *     tutti
     * @return quanti destinatari ricevono il promemoria, zero se tra gli scelti hanno già confermato tutti
     * @throws SecurityException se l'attore non è il Banco
     * @throws DatiComunicazioneNonValidiException se gli account scelti sono troppi o uno non è un identificativo
     * @throws RisorsaComunicazioniNonTrovataException se la comunicazione non esiste
     * @throws PromemoriaRavvicinatoException se tutti quelli da ricordare hanno avuto un promemoria nelle 24 ore
     */
    int sollecita(IdentitaAutenticata attore, UUID comunicazioneId, List<String> destinatari);
}
