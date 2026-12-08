package it.unina.picus.comunicazioni.api;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Porta di scrittura degli avvisi in-app prodotti da un annullamento. */
public interface AvvisiAnnullamentoApi {
    /**
     * Registra un solo avviso per richiesta e destinatario nella transazione chiamante.
     *
     * @param richiesta richiesta annullata con i riferimenti da mostrare nell'avviso
     * @param destinatari account coinvolti individuati dal modulo Richieste
     */
    void avvisaAnnullamento(RichiestaAnnullata richiesta, Set<UUID> destinatari);

    /**
     * Riferimenti della richiesta annullata conservati nell'avviso, così l'elenco degli avvisi si legge, si filtra e si
     * cerca senza leggere il dettaglio di ogni richiesta.
     *
     * @param richiestaId identificativo della richiesta annullata
     * @param nomeMisura nome della misura richiesta
     * @param comuneCodice codice del comune della richiesta
     * @param destinatario persona o nucleo a cui era destinata la misura
     * @param inviataIl istante di invio della richiesta
     * @param titolareId OPT che ha inviato la richiesta, cercabile per nome dal solo Banco
     * @param appuntamentoIl appuntamento concordato che l'annullamento fa saltare, {@code null} se non c'era
     */
    record RichiestaAnnullata(UUID richiestaId, String nomeMisura, String comuneCodice,
            DestinatarioMisura destinatario, Instant inviataIl, UUID titolareId, Instant appuntamentoIl) {}

    /** A chi era destinata la misura richiesta, nei termini di questo modulo. */
    enum DestinatarioMisura {
        /** Una persona. */
        PERSONA,
        /** Un nucleo familiare. */
        NUCLEO
    }
}
