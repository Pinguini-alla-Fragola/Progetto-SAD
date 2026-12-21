package it.unina.picus.agenti.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.mockito.Mockito;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.mock.web.MockHttpServletResponse;
import it.unina.picus.agenti.interno.applicazione.ServizioClientAssistenti;
import it.unina.picus.agenti.interno.applicazione.ServizioCollegamenti;
import it.unina.picus.utenze.api.AccessiAssistentiApi;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.DocumentiClientDiProva;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Collegamento di un assistente AI dall'inizio alla fine, con il server di autorizzazione e l'endpoint MCP reali: il
 * consenso nel browser dell'utente, lo scambio del codice con PKCE, gli strumenti sui due protocolli, il rinnovo che
 * cambia il token a ogni uso e tutti i modi in cui un collegamento si ferma.
 */
@IntegrazionePostgresql
@DisplayName("Assistenti AI: collegamento OAuth e chiamate a /mcp")
@Tag("task-603")
class CollegamentoAssistentiPostgresTest {

    private static final String DOMINIO = "assistente.example";
    private static final String CLIENT_ID = "https://" + DOMINIO + "/picus/client.json";
    private static final String RITORNO = "https://" + DOMINIO + "/callback";
    private static final String NOME = "Assistente di prova";
    private static final String LETTURA = "picus.lettura";
    private static final String AZIONI = "picus.azioni";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private DocumentiClientDiProva documenti;

    @Autowired
    private ServizioClientAssistenti client;

    @MockitoSpyBean
    private AccessiAssistentiApi accessi;

    @MockitoSpyBean
    private ServizioCollegamenti collegamenti;

    @MockitoSpyBean
    private AutorizzazioniAssistenti autorizzazioni;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private SessioneDiProva banco;
    private UUID opt;
    private SessioneDiProva browserOpt;
    private AssistenteDiProva assistente;

    @BeforeEach
    void prepara() throws Exception {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        banco = accesso.accedi(dati.banco("Banco di prova"));
        opt = dati.opt("OPT di prova", "napoli");
        browserOpt = accesso.accedi(opt);
        documenti.pubblica(new DocumentoClient(URI.create(CLIENT_ID), NOME, List.of(RITORNO)));
        assistente = new AssistenteDiProva(mvc, CLIENT_ID, RITORNO);
        cambiaRuolo("OPT", true);
        banco.post("/api/assistenti/impostazioni/domini", "{\"dominio\": \"" + DOMINIO + "\"}")
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Consenso, codice con PKCE, strumenti sui due protocolli e voci nel registro")
    void collegamentoCompleto() throws Exception {
        AssistenteDiProva.Token token = assistente.collega(browserOpt, LETTURA, AZIONI);

        assertThat(token.ambiti()).containsExactlyInAnyOrder(LETTURA, AZIONI);
        assertThat(token.durata()).isBetween(1, 600);
        assertThat(collegamentiAperti()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select refresh_impronta from agenti_collegamenti where account_id = ?",
                String.class, opt)).as("del token di rinnovo resta solo l'impronta")
                .hasSize(64).isNotEqualTo(token.rinnovo());

        assistente.precedente(token.accesso(), "tools/list", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.tools[*].name", hasItem("chi_sono")));
        assistente.precedente(token.accesso(), "tools/call", "{\"name\":\"chi_sono\",\"arguments\":{}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.isError").value(false))
                .andExpect(jsonPath("$.result.structuredContent.ruolo").value("OPT"));
        assistente.strumenti(token.accesso())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.tools[*].name", hasItem("chi_sono")));
        assistente.strumento(token.accesso(), "chi_sono", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.ruolo").value("OPT"))
                .andExpect(jsonPath("$.result.structuredContent.azioniPreparabili").value(true))
                .andExpect(jsonPath("$.result.structuredContent.fusoOrario").value("Europe/Rome"));

        assertThat(registro()).containsExactly(
                List.of("ASSISTENTE_COLLEGATO", "RIUSCITA", "OPT", "-"),
                List.of("ASSISTENTE_STRUMENTO", "RIUSCITA", "OPT", "chi_sono"),
                List.of("ASSISTENTE_STRUMENTO", "RIUSCITA", "OPT", "chi_sono"));
        browserOpt.get("/api/assistenti/collegamenti")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].nome").value(NOME))
                .andExpect(jsonPath("$[0].dominio").value(DOMINIO))
                .andExpect(jsonPath("$[0].ultimoUsoIl").isNotEmpty());
    }

    @Test
    @DisplayName("Un nuovo consenso dello stesso assistente prende il posto del precedente, che smette di valere")
    void nuovoConsensoSostituisce() throws Exception {
        AssistenteDiProva.Token primo = assistente.collega(browserOpt, LETTURA);
        AssistenteDiProva.Token secondo = assistente.collega(browserOpt, LETTURA, AZIONI);

        assertThat(collegamentiAperti()).isEqualTo(1);
        assistente.strumenti(primo.accesso()).andExpect(status().isUnauthorized());
        assistente.strumenti(secondo.accesso()).andExpect(status().isOk());
        browserOpt.get("/api/assistenti/account")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.collegati.length()").value(1))
                .andExpect(jsonPath("$.collegati[0].azioni").value(true));
    }

    @Test
    @DisplayName("Se il vincolo del database ferma il nuovo collegamento, il client riceve invalid_grant e nessun token")
    void collegamentoFermatoDalVincolo() throws Exception {
        Mockito.doThrow(new DataIntegrityViolationException("uk_agenti_collegamenti_aperto")).when(collegamenti)
                .aggiungi(Mockito.any(), Mockito.anyString(), Mockito.any());
        AssistenteDiProva.Richiesta richiesta = assistente.chiedi(browserOpt, LETTURA);
        String codice = AssistenteDiProva.parametri(assistente.acconsenti(browserOpt, richiesta, LETTURA)
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl()).get("code");

        assistente.scambia(codice, richiesta.verificatore())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_grant"))
                .andExpect(jsonPath("$.access_token").doesNotExist());
        assertThat(collegamentiAperti()).isZero();
    }

    @Test
    @DisplayName("Senza il permesso delle azioni l'assistente riceve la sola lettura")
    void soloLettura() throws Exception {
        AssistenteDiProva.Token token = assistente.collega(browserOpt, LETTURA);

        assertThat(token.ambiti()).containsExactly(LETTURA);
        assistente.strumento(token.accesso(), "chi_sono", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.azioniPreparabili").value(false));
    }

    @Test
    @DisplayName("Un client che non chiede ambiti ha la lettura")
    void letturaPredefinita() throws Exception {
        AssistenteDiProva.Richiesta richiesta = assistente.chiedi(browserOpt, "");

        assertThat(AssistenteDiProva.parametri(richiesta.consenso())).containsEntry("scope", LETTURA);
    }

    @Test
    @DisplayName("La pagina del consenso si apre solo per chi l'ha chiesto, con il ritorno all'assistente nella CSP")
    void paginaDelConsenso() throws Exception {
        AssistenteDiProva.Richiesta richiesta = assistente.chiedi(browserOpt, LETTURA + " " + AZIONI);

        browserOpt.esegui(get(URI.create(richiesta.consenso())))
                .andExpect(content().string(containsString("nella sua chat o in PICUS")))
                .andExpect(content().string(containsString("La conferma nella chat passa dall’assistente")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy",
                        containsString("form-action 'self' https://" + DOMINIO + ";")))
                .andExpect(content().string(containsString("Collegare " + NOME + "?")))
                .andExpect(content().string(containsString("name=\"scope\" value=\"" + AZIONI + "\"")));

        SessioneDiProva altraOpt = accesso.accedi(dati.opt("Altra OPT", "napoli"));
        altraOpt.esegui(get(URI.create(richiesta.consenso())))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", not(containsString(DOMINIO))))
                .andExpect(content().string(containsString("Collegamento non valido")));
        browserOpt.get(ConfigurazioneAssistenti.PAGINA_CONSENSO + "?client_id={c}&state=sconosciuto", CLIENT_ID)
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Collegamento non valido")));
        mvc.perform(get(URI.create(richiesta.consenso()))).andExpect(status().is3xxRedirection());
    }

    @Test
    @DisplayName("L'autorizzazione senza sessione manda al login di PICUS")
    void autorizzazioneSenzaSessione() throws Exception {
        String verificatore = AssistenteDiProva.verificatore();

        mvc.perform(assistente.autorizzazione(verificatore, "s", LETTURA, AssistenteDiProva.RISORSA, RITORNO))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    @DisplayName("Rifiutare il consenso torna all'assistente con access_denied e non collega nulla")
    void consensoRifiutato() throws Exception {
        AssistenteDiProva.Richiesta richiesta = assistente.chiedi(browserOpt, LETTURA);

        MvcResult risposta = assistente.acconsenti(browserOpt, richiesta)
                .andExpect(status().isFound()).andReturn();

        String indirizzo = risposta.getResponse().getRedirectedUrl();
        assertThat(indirizzo).startsWith(RITORNO + "?");
        assertThat(AssistenteDiProva.parametri(indirizzo)).containsEntry("error", "access_denied")
                .containsEntry("state", richiesta.statoClient());
        assertThat(collegamentiAperti()).isZero();
    }

    @Test
    @DisplayName("Indirizzo di ritorno non registrato, risorsa sbagliata o PKCE mancante: niente codice")
    void richiesteNonValide() throws Exception {
        String verificatore = AssistenteDiProva.verificatore();

        browserOpt.esegui(assistente.autorizzazione(verificatore, "s", LETTURA, AssistenteDiProva.RISORSA,
                        "https://" + DOMINIO + "/altro"))
                .andExpect(status().isBadRequest());
        String errore = browserOpt.esegui(assistente.autorizzazione(verificatore, "s", LETTURA,
                        "https://altro.example/mcp", RITORNO))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        assertThat(AssistenteDiProva.parametri(errore)).containsEntry("error", "invalid_target");
        String senzaPkce = browserOpt.esegui(get("/oauth2/authorize").queryParam("response_type", "code")
                        .queryParam("client_id", CLIENT_ID).queryParam("redirect_uri", RITORNO)
                        .queryParam("scope", LETTURA).queryParam("state", "s"))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        assertThat(AssistenteDiProva.parametri(senzaPkce)).containsEntry("error", "invalid_request");
    }

    @Test
    @DisplayName("Un client di un dominio non ammesso non arriva al consenso: la pagina spiega che il Banco è avvisato")
    void dominioNonAmmesso() throws Exception {
        String altro = "https://altro.example/client.json";
        documenti.pubblica(new DocumentoClient(URI.create(altro), "Altro assistente",
                List.of("https://altro.example/callback")));
        AssistenteDiProva sconosciuto = new AssistenteDiProva(mvc, altro, "https://altro.example/callback");

        String pagina = browserOpt.esegui(sconosciuto.autorizzazione(AssistenteDiProva.verificatore(), "s", LETTURA,
                        AssistenteDiProva.RISORSA, "https://altro.example/callback"))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        assertThat(pagina).endsWith(ConfigurazioneAssistenti.PAGINA_CONSENSO + "?bloccato=non-ammesso");
        browserOpt.get(ConfigurazioneAssistenti.PAGINA_CONSENSO + "?bloccato=non-ammesso")
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("abbiamo avvisato il Banco")))
                .andExpect(content().string(not(containsString("name=\"scope\""))));
        assertThat(jdbc.queryForObject("select count(*) from agenti_tentativi where host = 'altro.example'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("Un assistente senza documento usa quello custodito da PICUS, con le regole dei domini ammessi")
    void documentoCustodito() throws Exception {
        String clientId = "https://agent.meta.ai/muse";
        String ritorno = "https://agent.meta.ai/api/hatch/oauth/callback";
        AssistenteDiProva muse = new AssistenteDiProva(mvc, clientId, ritorno);

        String pagina = browserOpt.esegui(muse.autorizzazione(AssistenteDiProva.verificatore(), "s", LETTURA,
                        AssistenteDiProva.RISORSA, ritorno))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        assertThat(pagina).endsWith(ConfigurazioneAssistenti.PAGINA_CONSENSO + "?bloccato=non-ammesso");
        assertThat(jdbc.queryForObject("select client_nome from agenti_tentativi where host = 'agent.meta.ai'",
                String.class)).isEqualTo("Muse");

        banco.post("/api/assistenti/impostazioni/domini", "{\"dominio\": \"agent.meta.ai\"}")
                .andExpect(status().isOk());
        browserOpt.esegui(get(URI.create(muse.chiedi(browserOpt, LETTURA).consenso())))
                .andExpect(header().string("Content-Security-Policy",
                        containsString("form-action 'self' https://agent.meta.ai https://muse.ai;")));
        AssistenteDiProva.Token token = muse.collega(browserOpt, LETTURA);

        assertThat(token.ambiti()).containsExactly(LETTURA);
        assertThat(documenti.letture(URI.create(clientId))).as("nessuna lettura dalla rete").isZero();
        browserOpt.esegui(muse.autorizzazione(AssistenteDiProva.verificatore(), "s", LETTURA,
                        AssistenteDiProva.RISORSA, "https://agent.meta.ai/altro"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Il trasporto riceve il protocollo e l'origine senza le credenziali HTTP")
    void metadatiDelTrasporto() {
        var richiesta = new MockHttpServletRequest();
        richiesta.addHeader("Authorization", "Bearer valore-sintetico");
        richiesta.addHeader("X-Nota", "NOTA_SINTETICA");
        richiesta.addHeader("Origin", "https://picus.example");
        richiesta.addHeader("Mcp-Method", "tools/list");
        richiesta.setCookies(new Cookie("sessione", "esempio"));
        var trasporto = new RichiestaTrasportoMcp(richiesta);
        assertThat(trasporto.getCookies()).isNull();
        assertThat(trasporto.getHeader("authorization")).isNull();
        assertThat(Collections.list(trasporto.getHeaders("Authorization"))).isEmpty();
        assertThat(Collections.list(trasporto.getHeaderNames())).containsExactlyInAnyOrder("Origin", "Mcp-Method");
        assertThat(trasporto.getHeader("ORIGIN")).isEqualTo("https://picus.example");
        assertThat(Collections.list(trasporto.getHeaders("mcp-method"))).containsExactly("tools/list");
    }

    @Test
    @DisplayName("Il server senza sessione rifiuta la ripresa dei flussi e la cancellazione della sessione")
    void soloPost() throws Exception {
        var token = assistente.collega(browserOpt, LETTURA);
        for (var richiesta : List.of(get("/mcp"), delete("/mcp"))) {
            mvc.perform(richiesta.header(HttpHeaders.AUTHORIZATION, "Bearer " + token.accesso()))
                    .andExpect(status().isMethodNotAllowed()).andExpect(header().string(HttpHeaders.ALLOW, "POST, OPTIONS"));
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("I due trasporti registrano eventi separati senza contenuti del client o del messaggio")
    void logDeiTrasporti(CapturedOutput output) throws Exception {
        var token = assistente.collega(browserOpt, LETTURA);
        String dati = """
                {"protocolVersion":"2025-11-25","capabilities":{},
                 "clientInfo":{"name":"CLIENTE_SINTETICO","version":"VERSIONE_SINTETICA"}}
                """;
        assistente.precedente(token.accesso(), "initialize", dati).andExpect(status().isOk());
        assistente.strumento(token.accesso(), "chi_sono", "{}").andExpect(status().isOk());
        for (String versione : List.of("2025-11-25", AssistenteDiProva.VERSIONE_MODERNA)) {
            mvc.perform(post("/mcp").header(HttpHeaders.AUTHORIZATION, "Bearer " + token.accesso())
                            .header(HttpHeaders.ACCEPT, "application/json, text/event-stream")
                            .header("MCP-Protocol-Version", versione).header("Mcp-Method", "tools/list")
                            .contentType(MediaType.APPLICATION_JSON).content("MESSAGGIO_SINTETICO"))
                    .andExpect(status().is4xxClientError());
        }
        assertThat(output.getAll()).doesNotContain("CLIENTE_SINTETICO", "VERSIONE_SINTETICA", "MESSAGGIO_SINTETICO",
                token.accesso(), token.rinnovo());
        assertThat(output.getAll().lines().filter(riga -> riga.contains("MCP trasporto="))
                .map(riga -> riga.substring(riga.indexOf("MCP trasporto="))).toList())
                .containsExactly("MCP trasporto=precedente statoHttp=200", "MCP trasporto=moderno statoHttp=200",
                        "MCP trasporto=precedente statoHttp=400", "MCP trasporto=moderno statoHttp=400");
    }

    @Test
    @DisplayName("Dopo due rinnovi un token più vecchio viene respinto senza revocare il collegamento")
    void rinnovoNonPiuRiconoscibile() throws Exception {
        var primo = assistente.collega(browserOpt, LETTURA);
        var secondo = AssistenteDiProva.Token.da(assistente.rinnova(primo.rinnovo())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var terzo = AssistenteDiProva.Token.da(assistente.rinnova(secondo.rinnovo())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assistente.rinnova(primo.rinnovo()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_grant"));
        assertThat(collegamentiAperti()).isOne();
        assistente.rinnova(terzo.rinnovo()).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Le letture negative non si ripetono e non espellono i documenti validi")
    void cacheSeparata() {
        URI valido = URI.create(CLIENT_ID + "/attivo");
        documenti.pubblica(new DocumentoClient(valido, NOME, List.of(RITORNO)));
        assertThat(client.client(valido.toString())).isPresent();
        for (int i = 0; i <= 200; i++) {
            URI mancante = URI.create(CLIENT_ID + "/assente-" + i);
            assertThat(client.client(mancante.toString())).isEmpty();
            assertThat(client.client(mancante.toString())).isEmpty();
            assertThat(documenti.letture(mancante)).isOne();
        }
        assertThat(client.client(valido.toString())).isPresent();
        assertThat(documenti.letture(valido)).isOne();
    }

    @Test
    @DisplayName("Due scambi dello stesso codice creano un solo collegamento e restituiscono invalid_grant al secondo")
    void scambiConcorrenti() throws Exception {
        var richiesta = assistente.chiedi(browserOpt, LETTURA);
        String codice = AssistenteDiProva.parametri(assistente.acconsenti(browserOpt, richiesta, LETTURA)
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl()).get("code");
        // Entrambi gli scambi hanno già letto e validato il codice quando arrivano a save.
        var barriera = new CyclicBarrier(2);
        Mockito.doAnswer(invocazione -> {
            barriera.await(10, TimeUnit.SECONDS);
            return invocazione.callRealMethod();
        }).when(autorizzazioni).save(Mockito.any());

        verificaUsoSingolo(() -> assistente.scambia(codice, richiesta.verificatore()).andReturn().getResponse());
    }

    @Test
    @DisplayName("Due rinnovi già autorizzati ruotano una sola volta e restituiscono invalid_grant al secondo")
    void rinnoviConcorrenti() throws Exception {
        var primo = assistente.collega(browserOpt, LETTURA);
        var barriera = new CyclicBarrier(2);
        Mockito.doAnswer(invocazione -> {
            barriera.await(10, TimeUnit.SECONDS);
            return invocazione.callRealMethod();
        }).when(collegamenti).ruota(Mockito.anyString(), Mockito.anyString(), Mockito.anyString(),
                Mockito.any(), Mockito.any());

        verificaUsoSingolo(() -> assistente.rinnova(primo.rinnovo()).andReturn().getResponse());
    }

    private void verificaUsoSingolo(Callable<MockHttpServletResponse> richiesta) throws Exception {
        try (var esecutore = Executors.newFixedThreadPool(2)) {
            var chiamate = esecutore.invokeAll(List.of(richiesta, richiesta));
            var risposte = List.of(chiamate.getFirst().get(), chiamate.getLast().get());
            assertThat(risposte).extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(200, 400);
            var errore = risposte.stream().filter(r -> r.getStatus() == 400).findFirst().orElseThrow();
            assertThat(JsonPath.<String>read(errore.getContentAsString(), "$.error")).isEqualTo("invalid_grant");
            assertThat(collegamentiAperti()).isOne();
        }
    }

    @Test
    @DisplayName("Il riuso del token di rinnovo immediatamente precedente chiude il collegamento")
    void rinnovoARotazione() throws Exception {
        AssistenteDiProva.Token primo = assistente.collega(browserOpt, LETTURA);

        AssistenteDiProva.Token secondo = AssistenteDiProva.Token.da(assistente.rinnova(primo.rinnovo())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(secondo.rinnovo()).isNotEqualTo(primo.rinnovo());
        assertThat(secondo.ambiti()).containsExactly(LETTURA);
        assistente.strumento(secondo.accesso(), "chi_sono", "{}").andExpect(status().isOk());

        assistente.rinnova(primo.rinnovo())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_grant"));
        assertThat(collegamentiAperti()).as("il riuso chiude il collegamento").isZero();
        assistente.rinnova(secondo.rinnovo()).andExpect(status().isBadRequest());
        assistente.strumento(secondo.accesso(), "chi_sono", "{}").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("L'assistente che revoca il proprio token di rinnovo chiude il collegamento")
    void revocaDalClient() throws Exception {
        AssistenteDiProva.Token token = assistente.collega(browserOpt, LETTURA);

        assistente.revoca(token.rinnovo()).andExpect(status().isOk());

        assertThat(collegamentiAperti()).isZero();
        assistente.strumento(token.accesso(), "chi_sono", "{}").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Scollegare dalla pagina ferma subito anche il token di accesso già emesso")
    void scollegaDallaPagina() throws Exception {
        AssistenteDiProva.Token token = assistente.collega(browserOpt, LETTURA);
        String id = JsonPath.read(browserOpt.get("/api/assistenti/collegamenti").andReturn().getResponse()
                .getContentAsString(), "$[0].id");

        accesso.accedi(dati.opt("Altra OPT", "napoli")).delete("/api/assistenti/collegamenti/{id}", id)
                .andExpect(status().isForbidden());
        browserOpt.delete("/api/assistenti/collegamenti/{id}", id).andExpect(status().isNoContent());

        assistente.strumento(token.accesso(), "chi_sono", "{}")
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("invalid_token")));
        assistente.rinnova(token.rinnovo()).andExpect(status().isBadRequest());
        browserOpt.get("/api/assistenti/collegamenti").andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("Gli assistenti spenti per il ruolo ricevono 403; riaccesi, ripartono con lo stesso collegamento")
    void spentiDalBanco() throws Exception {
        AssistenteDiProva.Token token = assistente.collega(browserOpt, LETTURA);

        cambiaRuolo("OPT", false);

        assistente.strumento(token.accesso(), "chi_sono", "{}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("assistenti_spenti"));
        assistente.rinnova(token.rinnovo())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("access_denied"));
        assertThat(collegamentiAperti()).as("spegnere non scollega").isEqualTo(1);

        cambiaRuolo("OPT", true);
        assistente.strumento(token.accesso(), "chi_sono", "{}").andExpect(status().isOk());
    }

    @Test
    @DisplayName("Un ruolo spento non arriva ai token: lo scambio del codice è rifiutato")
    void ruoloSpentoAlConsenso() throws Exception {
        AssistenteDiProva.Richiesta richiesta = assistente.chiedi(browserOpt, LETTURA);
        String codice = AssistenteDiProva.parametri(assistente.acconsenti(browserOpt, richiesta, LETTURA)
                .andReturn().getResponse().getRedirectedUrl()).get("code");

        cambiaRuolo("OPT", false);

        assistente.scambia(codice, richiesta.verificatore())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("access_denied"));
        assertThat(collegamentiAperti()).isZero();
    }

    @Test
    @DisplayName("Un dominio tolto dal Banco ferma anche i token già emessi")
    void dominioTolto() throws Exception {
        AssistenteDiProva.Token token = assistente.collega(browserOpt, LETTURA);

        banco.delete("/api/assistenti/impostazioni/domini/{host}", DOMINIO).andExpect(status().isOk());

        assistente.strumento(token.accesso(), "chi_sono", "{}").andExpect(status().isUnauthorized());
        assistente.rinnova(token.rinnovo()).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Un cambio di password chiude il collegamento alla prima chiamata")
    void credenzialiCambiate() throws Exception {
        AssistenteDiProva.Token token = assistente.collega(browserOpt, LETTURA);

        jdbc.update("update utenze_account set versione_credenziali = versione_credenziali + 1 where id = ?", opt);

        assistente.strumento(token.accesso(), "chi_sono", "{}").andExpect(status().isUnauthorized());
        assertThat(collegamentiAperti()).isZero();
        assistente.rinnova(token.rinnovo()).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Un account revocato non usa più l'assistente: 401 e collegamento chiuso")
    void accountRevocato() throws Exception {
        AssistenteDiProva.Token token = assistente.collega(browserOpt, LETTURA);

        dati.impostaStatoAccount(opt, "REVOCATO");

        assistente.strumento(token.accesso(), "chi_sono", "{}").andExpect(status().isUnauthorized());
        assertThat(collegamentiAperti()).isZero();
        assistente.rinnova(token.rinnovo()).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Senza token: 401 con l'indirizzo dei metadati; metadati pubblici della risorsa e del server")
    void senzaTokenEMetadati() throws Exception {
        mvc.perform(post("/mcp").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString(
                        "resource_metadata=\"http://localhost:8080/.well-known/oauth-protected-resource/mcp\"")));
        mvc.perform(post("/mcp").header(HttpHeaders.AUTHORIZATION, "Bearer non-un-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/.well-known/oauth-protected-resource/mcp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resource").value(AssistenteDiProva.RISORSA))
                .andExpect(jsonPath("$.authorization_servers[0]").value("http://localhost:8080"))
                .andExpect(jsonPath("$.scopes_supported", hasItem(AZIONI)));
        mvc.perform(get("/.well-known/oauth-authorization-server"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issuer").value("http://localhost:8080"))
                .andExpect(jsonPath("$.code_challenge_methods_supported", hasItem("S256")))
                .andExpect(jsonPath("$.token_endpoint_auth_methods_supported").value("none"))
                .andExpect(jsonPath("$.introspection_endpoint").doesNotExist())
                .andExpect(jsonPath("$.introspection_endpoint_auth_methods_supported").doesNotExist())
                .andExpect(jsonPath("$.grant_types_supported.length()").value(2))
                .andExpect(jsonPath("$.client_id_metadata_document_supported").value(true));
    }

    @Test
    @DisplayName("Il client pubblico può rinnovare il collegamento ma non consultare i token")
    void nienteIntrospezionePerIlClientPubblico() throws Exception {
        var token = assistente.collega(browserOpt, LETTURA);
        mvc.perform(post("/oauth2/introspect").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("client_id", CLIENT_ID).param("grant_type", "refresh_token")
                        .param("token", token.rinnovo()))
                .andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.active").doesNotExist());
        assistente.rinnova(token.rinnovo()).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Una pagina di un altro sito non chiama /mcp, nemmeno con un token valido")
    void origineDiUnAltroSito() throws Exception {
        AssistenteDiProva.Token token = assistente.collega(browserOpt, LETTURA);

        mvc.perform(post("/mcp").header(HttpHeaders.AUTHORIZATION, "Bearer " + token.accesso())
                        .header(HttpHeaders.ORIGIN, "https://sito.example")
                        .header(HttpHeaders.ACCEPT, "application/json, text/event-stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{}}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Senza token Bearer, anche con la sessione del browser, /mcp risponde 401 con i metadati; con il "
            + "token il CSRF non serve")
    void senzaTokenSempre401() throws Exception {
        AssistenteDiProva.Token token = assistente.collega(browserOpt, LETTURA);
        String elenco = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{}}";
        MockHttpSession sessione = new MockHttpSession();

        mvc.perform(post("/mcp").contentType(MediaType.APPLICATION_JSON).content(elenco).session(sessione))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("resource_metadata=")));
        mvc.perform(post("/mcp").header(HttpHeaders.AUTHORIZATION, "Bearer !!!")
                        .contentType(MediaType.APPLICATION_JSON).content(elenco))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("invalid_token")));
        // Con il Bearer, che un altro sito non può allegare, il token CSRF non serve.
        mvc.perform(post("/mcp").header(HttpHeaders.AUTHORIZATION, "Bearer " + token.accesso())
                        .header(HttpHeaders.ACCEPT, "application/json, text/event-stream")
                        .contentType(MediaType.APPLICATION_JSON).content(elenco).session(sessione))
                .andExpect(status().isOk());
    }

    @Test
    @Tag("task-607")
    @DisplayName("QS-8D · Con venti letture MCP in corso la coda del Banco resta disponibile e la successiva riceve 429")
    void codaConAssistentiAlLimite() throws Exception {
        UUID richiesta = dati.richiesta(opt, dati.misura("M01"), "napoli", "IN_PROGRAMMAZIONE",
                Instant.parse("2026-11-20T08:00:00Z"));
        var token = dieciAssistentiInLettura();
        var entrate = new CountDownLatch(20);
        var riprendi = new CountDownLatch(1);
        // Il filtro ha già ammesso la chiamata. La teniamo in corso senza occupare una connessione al database.
        Mockito.doAnswer(chiamata -> {
            entrate.countDown();
            if (!riprendi.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Le letture MCP non sono state liberate");
            }
            return chiamata.callRealMethod();
        }).when(accessi).verifica(Mockito.any(UUID.class), Mockito.anyLong());

        try (var esecutore = Executors.newVirtualThreadPerTaskExecutor()) {
            var letture = new ArrayList<Future<String>>();
            try {
                for (String accessoMcp : token) {
                    // Due chiamate per account, sotto il limite individuale di quattro.
                    letture.add(esecutore.submit(() -> leggiIdentita(accessoMcp)));
                    letture.add(esecutore.submit(() -> leggiIdentita(accessoMcp)));
                }
                assertThat(entrate.await(15, TimeUnit.SECONDS)).as("venti chiamate ammesse dal filtro").isTrue();
                assistente.strumento(token.getFirst(), "chi_sono", "{}")
                        .andExpect(status().isTooManyRequests())
                        .andExpect(header().string(HttpHeaders.RETRY_AFTER, "1"))
                        .andExpect(jsonPath("$.error").value("troppe_chiamate"));
                banco.esegui(get("/banco/richieste/coda").accept(MediaType.APPLICATION_JSON))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.perStato.IN_PROGRAMMAZIONE").value(1))
                        .andExpect(jsonPath("$.elementi[0].richiesta.id").value(richiesta.toString()));
            } finally {
                riprendi.countDown();
            }
            var ruoli = new ArrayList<String>();
            for (var lettura : letture) {
                ruoli.add(lettura.get(20, TimeUnit.SECONDS));
            }
            assertThat(ruoli).as("due letture per ciascuno dei dieci account").hasSize(20);
            assertThat(Collections.frequency(ruoli, "BANCO")).as("letture del Banco").isEqualTo(2);
            assertThat(Collections.frequency(ruoli, "OPT")).as("letture delle cinque OPT").isEqualTo(10);
            assertThat(Collections.frequency(ruoli, "OPERATORE")).as("letture dei quattro operatori").isEqualTo(8);
        }
        assertThat(leggiIdentita(token.getFirst())).as("ritento dopo il rilascio dei posti").isEqualTo("BANCO");
    }

    private List<String> dieciAssistentiInLettura() throws Exception {
        cambiaRuolo("BANCO", true);
        cambiaRuolo("OPERATORE", true);
        var token = new ArrayList<String>();
        token.add(assistente.collega(banco, LETTURA).accesso());
        token.add(assistente.collega(browserOpt, LETTURA).accesso());
        for (int i = 1; i <= 4; i++) {
            var ente = dati.accountDelRuolo("OPT", "Ente " + i);
            var operatore = dati.accountDelRuolo("OPERATORE", "Operatore " + i);
            token.add(assistente.collega(accesso.accedi(ente), LETTURA).accesso());
            token.add(assistente.collega(accesso.accedi(operatore), LETTURA).accesso());
        }
        return token;
    }

    private String leggiIdentita(String token) throws Exception {
        var risposta = assistente.strumento(token, "chi_sono", "{}").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(risposta, "$.result.structuredContent.ruolo");
    }

    @Test
    @DisplayName("Oltre sessanta chiamate in un minuto: 429 con Retry-After")
    void troppeChiamate() throws Exception {
        AssistenteDiProva.Token token = assistente.collega(browserOpt, LETTURA);

        for (int i = 0; i < 60; i++) {
            assistente.precedente(token.accesso(), "tools/list", "{}").andExpect(status().isOk());
        }

        Mockito.clearInvocations(accessi);
        assistente.precedente(token.accesso(), "tools/list", "{}")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.error").value("troppe_chiamate"));
        Mockito.verifyNoInteractions(accessi);
    }

    @Test
    @DisplayName("Uno strumento di un altro ruolo o inesistente risponde con un errore per il modello")
    void strumentoSconosciuto() throws Exception {
        AssistenteDiProva.Token token = assistente.collega(browserOpt, LETTURA);

        assistente.precedente(token.accesso(), "tools/call", "{\"name\":\"non_esiste\",\"arguments\":{}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.error").exists());
        // la versione 2026-07-28 risponde agli errori JSON-RPC con 400
        assistente.strumento(token.accesso(), "non_esiste", "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").exists());

        assertThat(jdbc.queryForList("""
                select risorsa from registro_operazioni where operazione = 'ASSISTENTE_STRUMENTO'
                """, String.class)).as("due voci, senza il nome ricevuto").hasSize(2).containsOnlyNulls();
    }

    @Test
    @DisplayName("«Assistenti AI» è una scheda del profilo: l'indirizzo e i collegati arrivano dalle API dell'account")
    void schedaAssistenti() throws Exception {
        browserOpt.get("/assistenti")
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "/opt/dashboard?vista=assistenti#profilo"));
        browserOpt.get("/api/assistenti/account")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.indirizzo").value(AssistenteDiProva.RISORSA))
                .andExpect(jsonPath("$.collegati.length()").value(0))
                .andExpect(jsonPath("$.daConfermare.length()").value(0));

        assistente.collega(browserOpt, LETTURA, AZIONI);

        browserOpt.get("/api/assistenti/account")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.collegati[0].nome").value(NOME))
                .andExpect(jsonPath("$.collegati[0].azioni").value(true));
    }

    private void cambiaRuolo(String ruolo, boolean attivi) throws Exception {
        String letto = banco.get("/api/assistenti/impostazioni/ruoli/{r}", ruolo)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        int versione = JsonPath.read(letto, "$.versioneRecord");
        banco.put("/api/assistenti/impostazioni/ruoli/{r}",
                        "{\"attivi\": " + attivi + ", \"versioneRecord\": " + versione + "}", ruolo)
                .andExpect(status().isOk());
    }

    private int collegamentiAperti() {
        return jdbc.queryForObject("select count(*) from agenti_collegamenti where account_id = ? and revocato_il"
                + " is null", Integer.class, opt);
    }

    private List<List<String>> registro() {
        return jdbc.query("""
                        select operazione, esito, ruolo, coalesce(risorsa, '-') as risorsa
                        from registro_operazioni where account_id = ? and operazione like 'ASSISTENTE%' order by id
                        """,
                (riga, n) -> List.of(riga.getString(1), riga.getString(2), riga.getString(3), riga.getString(4)),
                opt);
    }
}
