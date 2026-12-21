package it.unina.picus.agenti.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.HttpRequestHandler;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.modern.server.HmacRequestStateCodec;
import io.modelcontextprotocol.modern.server.InputResponses;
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
import it.unina.picus.agenti.interno.applicazione.ConfermaInChat;
import it.unina.picus.agenti.interno.applicazione.EsitoStrumento;
import it.unina.picus.agenti.interno.applicazione.StrumentiAssistenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoAssistente;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.AzionePreparata;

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
 * stessi e passano da un solo adattatore ({@link Definizione}, {@link Risposta}); l'identità della chiamata arriva dal
 * filtro di sicurezza come attributo della richiesta.
 *
 * <p>Solo il server nuovo chiede conferme nella chat: quando un client dichiara l'elicitation in forma di modulo,
 * un'azione preparata torna come {@code input_required} con la domanda di PICUS e uno stato sigillato (HMAC, legato
 * all'account) che contiene azione, collegamento e impronta della richiesta. Alla nuova chiamata con la risposta
 * l'azione parte o si annulla una volta sola, perché la conferma è un comando condizionato sull'azione in attesa.</p>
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
            operatori del Banco coordinano le misure di accompagnamento. Lavori per un solo account e \
            vedi solo quello che quell'account vede in PICUS. Non ricevi dati personali di persone: richieste e \
            appuntamenti hanno solo stati, date, enti e conteggi. Le azioni non partono senza l'utente, tranne \
            segnare come lette le notifiche, che parte subito: ogni altro strumento di azione prepara una proposta che \
            l'utente conferma entro dieci minuti, nella chat se PICUS glielo chiede \
            o in PICUS. Rispondi in italiano e chiama chi_sono prima degli altri strumenti.""";
    /** Chiave della domanda di conferma nella chat. */
    static final String CONFERMA = "conferma";
    private static final String NON_VALIDA = "La risposta dell'utente non vale per questa richiesta: l'azione non è "
            + "partita. Chiama di nuovo lo strumento se l'utente lo vuole ancora.";

    private final StrumentiAssistenti strumenti;
    private final JsonMapper json;
    private final McpJsonMapper mapper;
    private final HttpServletMcpTransport moderno;
    private final HttpServletStatelessServerTransport precedente;
    private final McpServer serverModerno;
    private final McpStatelessSyncServer serverPrecedente;

    ServerMcp(StrumentiAssistenti strumenti, JsonMapper json, IndirizziAssistenti indirizzi, String versione) {
        this.strumenti = strumenti;
        this.json = json;
        this.mapper = McpJsonDefaults.getMapper();
        ServerHttpHeaderValidator origine = DefaultServerTransportSecurityValidator.builder()
                .allowedOrigin(OrigineAssistenti.di(indirizzi.emittente())).build();
        this.serverModerno = McpServer.builder()
                .serverInfo(new McpSchema.Implementation("picus", "PICUS", versione,
                        "Misure di accompagnamento del Banco Alimentare", null, null))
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
                        "Misure di accompagnamento del Banco Alimentare", null, null))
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
        boolean usaModerno = moderna(messaggio);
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

    /** {@return se la richiesta va al server nuovo} */
    static boolean moderna(HttpServletRequest richiesta) {
        return VERSIONE_MODERNA.equals(richiesta.getHeader(INTESTAZIONE_VERSIONE));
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
                .ttl(AzionePreparata.DURATA)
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

    // Adattatore unico: la definizione e la risposta di uno strumento valgono per entrambi i server.

    /**
     * Definizione di uno strumento, uguale nei due protocolli.
     *
     * @param nome nome
     * @param titolo titolo
     * @param descrizione descrizione per il modello
     * @param schema schema degli argomenti
     * @param lettura vero per gli strumenti che leggono soltanto
     */
    private record Definizione(String nome, String titolo, String descrizione, Map<String, Object> schema,
            boolean lettura) {

        static Definizione di(StrumentoAssistente strumento) {
            return new Definizione(strumento.nome(), strumento.titolo(), strumento.descrizione(),
                    strumento.schemaArgomenti(), strumento.ambito() == Ambito.LETTURA);
        }
    }

    /**
     * Risposta di uno strumento, uguale nei due protocolli.
     *
     * @param errore messaggio per il modello; {@code null} se riuscita
     * @param dati risultato strutturato; {@code null} se non riuscita
     * @param testo risultato come testo JSON; {@code null} se non riuscita
     */
    private record Risposta(String errore, Map<String, Object> dati, String testo) {
    }

    private Risposta risposta(EsitoStrumento esito) {
        if (esito.errata()) {
            return new Risposta(esito.errore(), null, null);
        }
        Map<String, Object> dati = strutturato(esito.dati());
        return new Risposta(null, dati, testo(dati));
    }

    // Server nuovo (2026-07-28): gli strumenti si cercano per ruolo a ogni richiesta.

    private final class StrumentiModerni implements McpSyncToolRepository {

        @Override
        public ToolsPage list(McpRequestContext contesto, String cursore) {
            return ToolsPage.of(chiamata(contesto.transportContext())
                    .map(chi -> strumenti.per(chi.identita().ruolo()).stream()
                            .map(strumento -> definizioneModerna(Definizione.di(strumento))).toList())
                    .orElse(List.of()));
        }

        @Override
        public McpSyncTool find(McpRequestContext contesto, String nome) {
            Optional<ChiamataAssistente> chi = chiamata(contesto.transportContext());
            return chi.flatMap(chiamata -> strumenti.trova(chiamata.identita().ruolo(), nome))
                    .map(strumento -> McpSyncTool.of(definizioneModerna(Definizione.di(strumento)),
                            (ctx, richiesta) -> McpSyncResponse.<McpSchema.CallToolOutcome>result(
                                    chiamaModerno(ctx, chi.get(), strumento.nome(), richiesta))))
                    .orElse(null);
        }
    }

    /**
     * Prima chiamata: esegue lo strumento e, se l'azione si conferma nella chat, chiede la conferma. Nuova chiamata con
     * lo stato: legge la risposta dell'utente e conferma o annulla l'azione.
     */
    private McpSchema.CallToolOutcome chiamaModerno(McpRequestContext ctx, ChiamataAssistente base, String nome,
            McpSchema.CallToolRequest richiesta) {
        McpSchema.ClientCapabilities capacita = ctx.clientCapabilities();
        ChiamataAssistente chi = base.conConfermaInChat(capacita != null && capacita.supportsElicitationForm());
        if (richiesta.requestState() != null) {
            return risultatoModerno(risposta(rispostaDallaChat(chi, nome, richiesta)));
        }
        EsitoStrumento esito = strumenti.esegui(chi, nome, richiesta.arguments());
        if (esito.inAttesaDiConferma()) {
            return domandaDiConferma(chi, nome, richiesta.arguments(), esito.conferma());
        }
        return risultatoModerno(risposta(esito));
    }

    private McpSchema.InputRequiredResult domandaDiConferma(ChiamataAssistente chi, String nome,
            Map<String, Object> argomenti, ConfermaInChat conferma) {
        Map<String, Object> campo = new LinkedHashMap<>();
        campo.put("type", "boolean");
        campo.put("title", "Confermo");
        campo.put("description", "Sì per far partire l'azione adesso, no per annullarla.");
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", Map.of(CONFERMA, campo));
        schema.put("required", List.of(CONFERMA));
        String domanda = "PICUS chiede conferma: " + conferma.etichetta() + ". " + conferma.riepilogo()
                + " Confermi? Se non rispondi entro dieci minuti non parte.";
        StatoConferma stato = new StatoConferma(conferma.azione().toString(), chi.collegamento(),
                impronta(nome, argomenti));
        return McpSchema.InputRequiredResult.builder()
                .elicit(CONFERMA, McpSchema.ElicitFormRequest.builder(domanda, schema).build())
                .requestState(json.writeValueAsString(stato))
                .build();
    }

    /**
     * Risposta dell'utente alla domanda di conferma. Lo stato arriva già aperto e verificato dal sigillo (account e
     * scadenza); qui si verifica che venga dallo stesso collegamento e dalla stessa richiesta.
     */
    private EsitoStrumento rispostaDallaChat(ChiamataAssistente chi, String nome,
            McpSchema.CallToolRequest richiesta) {
        StatoConferma stato;
        UUID azione;
        try {
            stato = json.readValue(richiesta.requestState(), StatoConferma.class);
            azione = UUID.fromString(stato.azione());
        } catch (RuntimeException e) {
            return new EsitoStrumento(null, NON_VALIDA);
        }
        if (!chi.collegamento().equals(stato.collegamento())
                || !impronta(nome, richiesta.arguments()).equals(stato.impronta())) {
            return new EsitoStrumento(null, NON_VALIDA);
        }
        McpSchema.ElicitResult letta = null;
        if (richiesta.inputResponses() != null && richiesta.inputResponses().containsKey(CONFERMA)) {
            try {
                letta = InputResponses.get(richiesta.inputResponses(), CONFERMA, McpSchema.ElicitResult.class,
                        mapper);
            } catch (RuntimeException e) {
                letta = null;
            }
        }
        boolean confermata = letta != null && letta.action() == McpSchema.ElicitResult.Action.ACCEPT
                && letta.content() != null && Boolean.TRUE.equals(letta.content().get(CONFERMA));
        return strumenti.rispostaDallaChat(chi, azione, confermata);
    }

    /** Impronta di nome e argomenti, con le chiavi in ordine: lo stato vale solo per la stessa richiesta. */
    private String impronta(String nome, Map<String, Object> argomenti) {
        Map<String, Object> ordinati = argomenti == null ? Map.of() : new TreeMap<>(argomenti);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    (nome + "\n" + json.writeValueAsString(ordinati)).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 non disponibile", e);
        }
    }

    /**
     * Stato affidato al client tra la domanda e la risposta, sigillato dal server.
     *
     * @param azione azione da confermare
     * @param collegamento collegamento che l'ha preparata
     * @param impronta impronta di nome e argomenti della chiamata
     */
    record StatoConferma(String azione, String collegamento, String impronta) {
    }

    private static McpSchema.Tool definizioneModerna(Definizione definizione) {
        return McpSchema.Tool.builder(definizione.nome(), definizione.schema())
                .title(definizione.titolo())
                .description(definizione.descrizione())
                .annotations(McpSchema.ToolAnnotations.builder().title(definizione.titolo())
                        .readOnlyHint(definizione.lettura()).destructiveHint(false)
                        .idempotentHint(definizione.lettura()).openWorldHint(false).build())
                .build();
    }

    private static McpSchema.CallToolResult risultatoModerno(Risposta risposta) {
        if (risposta.errore() != null) {
            return McpSchema.CallToolResult.builder()
                    .addContent(McpSchema.TextContent.builder(risposta.errore()).build()).isError(true).build();
        }
        return McpSchema.CallToolResult.builder()
                .addContent(McpSchema.TextContent.builder(risposta.testo()).build())
                .structuredContent(risposta.dati()).build();
    }

    // Server precedente (2025-11-25 e prima): tutti gli strumenti registrati, filtrati per ruolo. Le azioni si
    // confermano sempre in PICUS.

    private McpStatelessServerFeatures.SyncToolSpecification specificaPrecedente(StrumentoAssistente strumento) {
        Definizione definizione = Definizione.di(strumento);
        var tool = io.modelcontextprotocol.spec.McpSchema.Tool.builder(definizione.nome(), definizione.schema())
                .title(definizione.titolo())
                .description(definizione.descrizione())
                .annotations(io.modelcontextprotocol.spec.McpSchema.ToolAnnotations.builder()
                        .title(definizione.titolo()).readOnlyHint(definizione.lettura()).destructiveHint(false)
                        .idempotentHint(definizione.lettura()).openWorldHint(false).build())
                .build();
        return new McpStatelessServerFeatures.SyncToolSpecification(tool, (contesto, richiesta) ->
                risultatoPrecedente(risposta(chiamata(contesto)
                        .map(chi -> strumenti.esegui(chi, strumento.nome(), richiesta.arguments()))
                        .orElseGet(() -> new EsitoStrumento(null, "Chiamata senza un account di PICUS.")))));
    }

    private static io.modelcontextprotocol.spec.McpSchema.CallToolResult risultatoPrecedente(Risposta risposta) {
        var risultato = io.modelcontextprotocol.spec.McpSchema.CallToolResult.builder();
        if (risposta.errore() != null) {
            return risultato.addTextContent(risposta.errore()).isError(true).build();
        }
        return risultato.addTextContent(risposta.testo()).structuredContent(risposta.dati()).isError(false).build();
    }
}
