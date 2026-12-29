package it.unina.picus.agenti.web;

import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;

/** Costanti dell'endpoint MCP condivise tra il filtro di sicurezza, il server e la vista per i trasporti. */
final class ProtocolloMcp {

    /** Attributo della richiesta con la {@link ChiamataAssistente} verificata. */
    static final String ATTRIBUTO_CHIAMATA = ChiamataAssistente.class.getName();
    /** Intestazione con la versione del protocollo. */
    static final String INTESTAZIONE_VERSIONE = "MCP-Protocol-Version";
    /** Corpo massimo di una richiesta all'endpoint MCP. */
    static final int DIMENSIONE_MASSIMA = 64 * 1024;

    private ProtocolloMcp() {
    }
}
