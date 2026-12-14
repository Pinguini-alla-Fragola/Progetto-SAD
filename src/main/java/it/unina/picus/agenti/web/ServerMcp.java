package it.unina.picus.agenti.web;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.HttpRequestHandler;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.modern.server.HmacRequestStateCodec;
import io.modelcontextprotocol.modern.server.McpRequestContext;
import io.modelcontextprotocol.modern.server.McpServer;
import io.modelcontextprotocol.modern.server.McpSyncResponse;
import io.modelcontextprotocol.modern.server.feature.McpSyncTool;
import io.modelcontextprotocol.modern.server.feature.McpSyncToolRepository;
import io.modelcontextprotocol.modern.server.feature.ToolsFeature;
import io.modelcontextprotocol.modern.server.feature.ToolsPage;
import io.modelcontextprotocol.modern.server.transport.HttpServletMcpTransport;
import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import io.modelcontextprotocol.server.transport.ServerHttpHeaderValidator;

import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.EsitoStrumento;
import it.unina.picus.agenti.interno.applicazione.StrumentiAssistenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoAssistente;
import it.unina.picus.agenti.interno.dominio.Ambito;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import jakarta.servlet.Servlet;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Il server MCP di PICUS su {@code /mcp}, senza stato. Parla la versione 2026-07-28 del protocollo e, per i client che
 * non la conoscono ancora, la 2025-11-25 e le precedenti senza sessione: una richiesta con
 * {@code MCP-Protocol-Version: 2026-07-28} va al server nuovo, tutte le altre al precedente. Gli strumenti sono gli
 * stessi; l'identità della chiamata arriva dal filtro di sicurezza come attributo della richiesta.
 */
final class ServerMcp implements HttpRequestHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ServerMcp.class);

    /** Attributo della richiesta con la {@link ChiamataAssistente} verificata. */
    static final String ATTRIBUTO_CHIAMATA = ChiamataAssistente.class.getName();
    /** Versione del protocollo servita dal server nuovo. */
    static final String VERSIONE_MODERNA = McpSchema.LATEST_PROTOCOL_VERSION;
    /** Intestazione con la versione del protocollo. */
    static final String INTESTAZIONE_VERSIONE = "MCP-Protocol-Version";

    /** Generatore della chiave del sigillo, uno per tutto il processo. */
    private static final SecureRandom CASUALE = new SecureRandom();
    private static final String ISTRUZIONI = """
            PICUS è la piattaforma con cui il Banco Alimentare, le organizzazioni partner territoriali (OPT) e gli \
            operatori dei servizi sociali coordinano le richieste di aiuto alimentare. Lavori per un solo account e \
            vedi solo quello che quell'account vede in PICUS. Non ricevi dati personali di persone: richieste e \
            appuntamenti hanno solo stati, date, enti e conteggi. Le azioni non si eseguono da qui: uno strumento di \
            azione prepara una proposta che l'utente conferma in PICUS entro dieci minuti. Rispondi in italiano e \
            chiama chi_sono prima degli altri strumenti.""";

    private final StrumentiAssistenti strumenti;
    private final JsonMapper json;
    private final HttpServletMcpTransport moderno;
    private final HttpServletStatelessServerTransport precedente;
    private final McpServer serverModerno;
    private final McpStatelessSyncServer serverPrecedente;

    ServerMcp(StrumentiAssistenti strumenti, JsonMapper json, IndirizziAssistenti indirizzi, String versione) {
        this.strumenti = strumenti;
        this.json = json;
        McpJsonMapper mapper = McpJsonDefaults.getMapper();
        ServerHttpHeaderValidator origine = DefaultServerTransportSecurityValidator.builder()
                .allowedOrigin(OrigineAssistenti.di(indirizzi.emittente())).build();
        this.serverModerno = McpServer.builder()
                .serverInfo(new McpSchema.Implementation("picus", "PICUS", versione,
                        "Richieste di aiuto alimentare del Banco Alimentare", null, null))
                .instructions(ISTRUZIONI)
                .jsonMapper(mapper)
                .requestStateCodec(statoDelleRichieste(mapper))
                .feature(ToolsFeature.ofSync(new StrumentiModerni()))
                .build();
        this.moderno = HttpServletMcpTransport.builder(serverModerno)
                .jsonMapper(mapper)
                .endpoint(IndirizziAssistenti.PERCORSO_MCP)
                .contextExtractor(ServerMcp::contesto)
                .httpHeaderValidator(origine)
                .maxRequestSize(FiltroChiamateAssistenti.DIMENSIONE_MASSIMA)
                .build();
        this.precedente = HttpServletStatelessServerTransport.builder()
                .jsonMapper(mapper)
                .messageEndpoint(IndirizziAssistenti.PERCORSO_MCP)
                .contextExtractor(ServerMcp::contesto)
                .httpHeaderValidator(origine)
                .maxRequestSize(FiltroChiamateAssistenti.DIMENSIONE_MASSIMA)
                .build();
        this.serverPrecedente = io.modelcontextprotocol.server.McpServer.sync(precedente)
                .serverInfo(new io.modelcontextprotocol.spec.McpSchema.Implementation("picus", "PICUS", versione,
                        "Richieste di aiuto alimentare del Banco Alimentare", null, null))
                .instructions(ISTRUZIONI)
                .capabilities(io.modelcontextprotocol.spec.McpSchema.ServerCapabilities.builder().tools(false)
                        .build())
                .jsonMapper(mapper)
                .immediateExecution(true)
                .tools(strumenti.tutti().stream().map(this::specificaPrecedente).toList())
                .addToolFilter((contesto, strumento) -> chiamata(contesto)
                        .flatMap(chi -> strumenti.trova(chi.identita().ruolo(), strumento.name())).isPresent())
                .build();
    }

    /**
     * Serve le chiamate POST a {@code /mcp}. Il server è senza stato e non offre flussi da riprendere
     * o sessioni da eliminare. Al servlet consegna solo le intestazioni del protocollo. I log interni dell'SDK
     * sono disattivati in {@code application.yml}. Per entrambi i trasporti il solo evento tecnico contiene
     * il nome locale del trasporto e l'esito HTTP, senza campi del client né messaggi delle eccezioni.
     *
     * @param richiesta richiesta HTTP, già autenticata
     * @param risposta risposta HTTP
     * @throws IOException se la risposta non si può scrivere
     * @throws ServletException se il trasporto fallisce
     */
    @Override
    public void handleRequest(HttpServletRequest richiesta, HttpServletResponse risposta)
            throws IOException, ServletException {
        if (!"POST".equals(richiesta.getMethod())) {
            risposta.setHeader(HttpHeaders.ALLOW, "POST, OPTIONS");
            if (!"OPTIONS".equals(richiesta.getMethod())) {
                risposta.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
            }
            return;
        }
        var messaggio = new RichiestaTrasportoMcp(richiesta);
        boolean usaModerno = VERSIONE_MODERNA.equals(messaggio.getHeader(INTESTAZIONE_VERSIONE));
        Servlet trasporto = usaModerno ? moderno : precedente;
        String protocollo = usaModerno ? "moderno" : "precedente";
        try {
            trasporto.service(messaggio, risposta);
            LOG.info("MCP trasporto={} statoHttp={}", protocollo, risposta.getStatus());
        } catch (IOException | ServletException | RuntimeException errore) {
            LOG.error("MCP trasporto={} errore di trasporto", protocollo);
            throw errore;
        }
    }

    /** Chiude i due server all'arresto, lasciando finire le chiamate in corso. */
    void chiudi() {
        serverModerno.closeGracefully();
        serverPrecedente.closeGracefully();
    }

    /**
     * Sigillo dello stato che il server nuovo affida al client tra due richieste: chiave di questo processo (PICUS ha
     * un solo processo applicativo) e stato legato all'account della chiamata, così non passa a un altro account.
     */
    private static HmacRequestStateCodec statoDelleRichieste(McpJsonMapper mapper) {
        byte[] chiave = new byte[32];
        CASUALE.nextBytes(chiave);
        return HmacRequestStateCodec.builder()
                .key(chiave)
                .jsonMapper(mapper)
                .principalExtractor(contesto -> chiamata(contesto)
                        .map(chi -> chi.identita().accountId().toString()).orElse(null))
                .build();
    }

    private static McpTransportContext contesto(HttpServletRequest richiesta) {
        Object chiamata = richiesta.getAttribute(ATTRIBUTO_CHIAMATA);
        return chiamata == null ? McpTransportContext.EMPTY
                : McpTransportContext.create(Map.of(ATTRIBUTO_CHIAMATA, chiamata));
    }

    private static Optional<ChiamataAssistente> chiamata(McpTransportContext contesto) {
        return contesto != null && contesto.get(ATTRIBUTO_CHIAMATA) instanceof ChiamataAssistente chiamata
                ? Optional.of(chiamata) : Optional.empty();
    }

    private Map<String, Object> strutturato(Object dati) {
        return json.convertValue(dati, new TypeReference<Map<String, Object>>() {
        });
    }

    private String testo(Map<String, Object> strutturato) {
        return json.writeValueAsString(strutturato);
    }

    // Server nuovo (2026-07-28): gli strumenti si cercano per ruolo a ogni richiesta.

    private final class StrumentiModerni implements McpSyncToolRepository {

        @Override
        public ToolsPage list(McpRequestContext contesto, String cursore) {
            return ToolsPage.of(chiamata(contesto.transportContext())
                    .map(chi -> strumenti.per(chi.identita().ruolo()).stream().map(ServerMcp::definizioneModerna)
                            .toList())
                    .orElse(List.of()));
        }

        @Override
        public McpSyncTool find(McpRequestContext contesto, String nome) {
            Optional<ChiamataAssistente> chi = chiamata(contesto.transportContext());
            return chi.flatMap(chiamata -> strumenti.trova(chiamata.identita().ruolo(), nome))
                    .map(strumento -> McpSyncTool.of(definizioneModerna(strumento), (ctx, richiesta) ->
                            McpSyncResponse.<McpSchema.CallToolOutcome>result(risultatoModerno(
                                    strumenti.esegui(chi.get(), strumento.nome(), richiesta.arguments())))))
                    .orElse(null);
        }
    }

    private static McpSchema.Tool definizioneModerna(StrumentoAssistente strumento) {
        boolean lettura = strumento.ambito() == Ambito.LETTURA;
        return McpSchema.Tool.builder(strumento.nome(), strumento.schemaArgomenti())
                .title(strumento.titolo())
                .description(strumento.descrizione())
                .annotations(McpSchema.ToolAnnotations.builder().title(strumento.titolo()).readOnlyHint(lettura)
                        .destructiveHint(false).idempotentHint(lettura).openWorldHint(false).build())
                .build();
    }

    private McpSchema.CallToolResult risultatoModerno(EsitoStrumento esito) {
        if (esito.errata()) {
            return McpSchema.CallToolResult.builder()
                    .addContent(McpSchema.TextContent.builder(esito.errore()).build()).isError(true).build();
        }
        Map<String, Object> dati = strutturato(esito.dati());
        return McpSchema.CallToolResult.builder()
                .addContent(McpSchema.TextContent.builder(testo(dati)).build()).structuredContent(dati).build();
    }

    // Server precedente (2025-11-25 e prima): tutti gli strumenti registrati, filtrati per ruolo.

    private McpStatelessServerFeatures.SyncToolSpecification specificaPrecedente(StrumentoAssistente strumento) {
        boolean lettura = strumento.ambito() == Ambito.LETTURA;
        var definizione = io.modelcontextprotocol.spec.McpSchema.Tool.builder(strumento.nome(),
                        strumento.schemaArgomenti())
                .title(strumento.titolo())
                .description(strumento.descrizione())
                .annotations(io.modelcontextprotocol.spec.McpSchema.ToolAnnotations.builder()
                        .title(strumento.titolo()).readOnlyHint(lettura).destructiveHint(false)
                        .idempotentHint(lettura).openWorldHint(false).build())
                .build();
        return new McpStatelessServerFeatures.SyncToolSpecification(definizione, (contesto, richiesta) ->
                risultatoPrecedente(chiamata(contesto)
                        .map(chi -> strumenti.esegui(chi, strumento.nome(), richiesta.arguments()))
                        .orElseGet(() -> new EsitoStrumento(null, "Chiamata senza un account di PICUS."))));
    }

    private io.modelcontextprotocol.spec.McpSchema.CallToolResult risultatoPrecedente(EsitoStrumento esito) {
        var risultato = io.modelcontextprotocol.spec.McpSchema.CallToolResult.builder();
        if (esito.errata()) {
            return risultato.addTextContent(esito.errore()).isError(true).build();
        }
        Map<String, Object> dati = strutturato(esito.dati());
        return risultato.addTextContent(testo(dati)).structuredContent(dati).isError(false).build();
    }
}
