package it.unina.picus.agenti.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.ConfermaAzioni;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.ServizioCollegamenti;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti;
import it.unina.picus.agenti.interno.applicazione.StrumentiAssistenti;
import it.unina.picus.agenti.interno.applicazione.StrumentiDiProva;
import it.unina.picus.agenti.interno.applicazione.StrumentoAssistente;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;
import it.unina.picus.utenze.api.AccessiAssistentiApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import tools.jackson.databind.json.JsonMapper;

/** Il filtro e il server MCP veri, sui due protocolli: ogni chiamata a uno strumento lascia una voce, una sola. */
@DisplayName("Assistenti AI: le chiamate rifiutate restano nel registro")
@Tag("unit")
@Tag("task-603")
class FiltroChiamateAssistentiTest {

    private static final String PRECEDENTE = "2025-11-25";
    private static final Instant ADESSO = Instant.parse("2026-12-13T09:00:00Z");
    private static final String CLIENT = "https://assistente.example/client.json";
    private static final IdentitaAutenticata OPT = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);

    private final List<String> voci = new ArrayList<>();
    private FiltroChiamateAssistenti filtro;
    private ServerMcp server;

    @BeforeEach
    void prepara() {
        Clock orologio = Clock.fixed(ADESSO, ZoneOffset.UTC);
        JsonMapper json = JsonMapper.builder().build();
        IndirizziAssistenti indirizzi = IndirizziAssistenti.da("https://picus.example");
        StrumentiAssistenti strumenti = StrumentiDiProva.crea(List.of(
                new Strumento("leggi", Ambito.LETTURA, EnumSet.of(RuoloUtente.OPT)),
                new Strumento("prepara", Ambito.AZIONI, EnumSet.of(RuoloUtente.OPT)),
                new Strumento("solo_banco", Ambito.LETTURA, EnumSet.of(RuoloUtente.BANCO))),
                (istante, operazione, stato, account, ruolo, ip, risorsa) ->
                        voci.add(operazione + " " + stato + " " + ruolo + " " + risorsa),
                orologio, mock(ConfermaAzioni.class));
        ServizioCollegamenti collegamenti = mock(ServizioCollegamenti.class);
        when(collegamenti.attivo("c1")).thenReturn(Optional.of(new Collegamento("c1", OPT.accountId(),
                RuoloUtente.OPT, 1, CLIENT, "Assistente di prova", Set.of(Ambito.LETTURA), ADESSO, null, null, null)));
        ServizioImpostazioniAssistenti impostazioni = mock(ServizioImpostazioniAssistenti.class);
        when(impostazioni.dominiAmmessi()).thenReturn(new DominiAmmessi(Set.of("assistente.example")));
        when(impostazioni.attivi(RuoloUtente.OPT)).thenReturn(true);
        AccessiAssistentiApi accessi = mock(AccessiAssistentiApi.class);
        when(accessi.verifica(any(), anyLong())).thenReturn(Optional.of(OPT));
        filtro = new FiltroChiamateAssistenti(collegamenti, impostazioni, strumenti, accessi,
                new LimitiChiamate<>(orologio), new BearerTokenAuthenticationEntryPoint(), indirizzi, json);
        server = new ServerMcp(strumenti, json, indirizzi, "prova");
    }

    @AfterEach
    void chiudi() {
        SecurityContextHolder.clearContext();
        server.chiudi();
    }

    @ParameterizedTest
    @ValueSource(strings = {PRECEDENTE, ServerMcp.VERSIONE_MODERNA})
    @DisplayName("Un'azione senza permesso lascia una voce 403 con il nome dello strumento")
    void senzaPermesso(String versione) throws Exception {
        MockHttpServletResponse risposta = chiama(versione, "prepara", Ambito.LETTURA);

        assertThat(risposta.getStatus()).isEqualTo(403);
        assertThat(risposta.getHeader("WWW-Authenticate")).contains("insufficient_scope");
        assertThat(voci).containsExactly("ASSISTENTE_STRUMENTO 403 OPT prepara");
    }

    @ParameterizedTest
    @ValueSource(strings = {PRECEDENTE, ServerMcp.VERSIONE_MODERNA})
    @DisplayName("Uno strumento inesistente lascia una voce 404 senza il testo ricevuto")
    void inesistente(String versione) throws Exception {
        chiama(versione, "nome_scritto_dal_client", Ambito.LETTURA);

        assertThat(voci).containsExactly("ASSISTENTE_STRUMENTO 404 OPT null");
    }

    @ParameterizedTest
    @ValueSource(strings = {PRECEDENTE, ServerMcp.VERSIONE_MODERNA})
    @DisplayName("Uno strumento di un altro ruolo lascia una sola voce 404")
    void altroRuolo(String versione) throws Exception {
        chiama(versione, "solo_banco", Ambito.LETTURA);

        assertThat(voci).containsExactly("ASSISTENTE_STRUMENTO 404 OPT null");
    }

    @ParameterizedTest
    @ValueSource(strings = {PRECEDENTE, ServerMcp.VERSIONE_MODERNA})
    @DisplayName("Una chiamata riuscita lascia una sola voce")
    void riuscita(String versione) throws Exception {
        assertThat(chiama(versione, "leggi", Ambito.LETTURA).getStatus()).isEqualTo(200);

        assertThat(voci).containsExactly("ASSISTENTE_STRUMENTO 200 OPT leggi");
    }

    private MockHttpServletResponse chiama(String versione, String strumento, Ambito... ambiti) throws Exception {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "ES256").subject(OPT.accountId().toString())
                .claim(TokenAssistenti.CLAIM_VERSIONE, 1L).claim(TokenAssistenti.CLAIM_COLLEGAMENTO, "c1")
                .claim(TokenAssistenti.CLAIM_RUOLO, "OPT").claim(TokenAssistenti.CLAIM_CLIENT, CLIENT).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, Stream.of(ambiti)
                .map(ambito -> new SimpleGrantedAuthority("SCOPE_" + ambito.valore())).toList()));
        MockHttpServletRequest richiesta = new MockHttpServletRequest("POST", IndirizziAssistenti.PERCORSO_MCP);
        richiesta.setAsyncSupported(true);
        richiesta.setContentType(MediaType.APPLICATION_JSON_VALUE);
        richiesta.addHeader("Accept", "application/json, text/event-stream");
        richiesta.addHeader(ProtocolloMcp.INTESTAZIONE_VERSIONE, versione);
        richiesta.addHeader("Mcp-Method", "tools/call");
        richiesta.addHeader("Mcp-Name", strumento);
        String meta = versione.equals(PRECEDENTE) ? "" : """
                ,"_meta":{"io.modelcontextprotocol/protocolVersion":"%s",\
                "io.modelcontextprotocol/clientInfo":{"name":"prova","version":"1"},\
                "io.modelcontextprotocol/clientCapabilities":{}}""".formatted(versione);
        richiesta.setContent(("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\""
                + strumento + "\",\"arguments\":{}" + meta + "}}").getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse risposta = new MockHttpServletResponse();
        filtro.doFilter(richiesta, risposta, (servita, uscita) -> server.handleRequest(
                (jakarta.servlet.http.HttpServletRequest) servita, (jakarta.servlet.http.HttpServletResponse) uscita));
        return risposta;
    }

    private record Strumento(String nome, Ambito ambito, Set<RuoloUtente> ruoli) implements StrumentoAssistente {

        @Override
        public String titolo() {
            return nome;
        }

        @Override
        public String descrizione() {
            return "Strumento di prova";
        }

        @Override
        public Map<String, Object> schemaArgomenti() {
            return SchemaArgomenti.oggetto().mappa();
        }

        @Override
        public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
            return Map.of("fatto", true);
        }
    }
}
