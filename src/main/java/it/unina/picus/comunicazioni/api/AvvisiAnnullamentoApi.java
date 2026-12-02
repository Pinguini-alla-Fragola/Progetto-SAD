package it.unina.picus.comunicazioni.api;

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
     * Riferimenti della richiesta annullata conservati nell'avviso, così l'elenco degli avvisi resta
     * ricercabile per misura e comune senza leggere il dettaglio di ogni richiesta.
     *
     * @param richiestaId identificativo della richiesta annullata
     * @param nomeMisura nome della misura richiesta
     * @param comuneCodice codice del comune della richiesta
     */
    record RichiestaAnnullata(UUID richiestaId, String nomeMisura, String comuneCodice) {}
}
