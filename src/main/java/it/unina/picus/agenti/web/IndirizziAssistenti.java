package it.unina.picus.agenti.web;

/**
 * Indirizzi pubblici degli assistenti, ricavati da {@code picus.app.base-url}: lo stesso indirizzo da cui si aprono
 * PICUS e le passkey.
 *
 * @param emittente emittente dei token e indirizzo del server di autorizzazione
 * @param risorsa indirizzo dell'endpoint MCP, che è anche il pubblico ({@code aud}) dei token
 * @param metadatiRisorsa indirizzo dei metadati della risorsa protetta (RFC 9728)
 */
record IndirizziAssistenti(String emittente, String risorsa, String metadatiRisorsa) {

    /** Percorso dell'endpoint MCP. */
    static final String PERCORSO_MCP = "/mcp";
    /** Percorso dei metadati della risorsa protetta per l'endpoint MCP. */
    static final String PERCORSO_METADATI = "/.well-known/oauth-protected-resource" + PERCORSO_MCP;

    static IndirizziAssistenti da(String baseUrl) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return new IndirizziAssistenti(base, base + PERCORSO_MCP, base + PERCORSO_METADATI);
    }
}
