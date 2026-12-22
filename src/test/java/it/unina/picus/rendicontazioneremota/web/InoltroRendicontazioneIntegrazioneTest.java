package it.unina.picus.rendicontazioneremota.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.Random;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.http.RequestMethod;
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import it.unina.picus.rendicontazioneremota.interno.applicazione.InoltroRendicontazione;
import it.unina.picus.rendicontazioneremota.interno.applicazione.RendicontazioneNonDisponibileException;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SbloccoImpostazioni;
import it.unina.picus.shared.interno.TokenInterni;

/**
 * PICUS con l'interruttore acceso davanti a un servizio finto (WireMock): i filtri di PICUS restano davanti
 * all'inoltro, le intestazioni cambiano come dice il contratto, i file passano interi e un servizio lento, caduto o in
 * errore diventa un 503 con il messaggio per il browser. L'healthcheck di PICUS non dipende dal servizio.
 */
@IntegrazionePostgresql
@Import(InoltroRendicontazioneIntegrazioneTest.TokenDiProva.class)
@TestPropertySource(properties = {
        "picus.rendicontazione.remota=true",
        "picus.rendicontazione.timeout.risposta=PT1S",
        "picus.rendicontazione.timeout.esportazione=PT10S",
        "picus.utenze.impostazioni-banco.password=" + InoltroRendicontazioneIntegrazioneTest.PASSWORD_IMPOSTAZIONI})
@DisplayName("Inoltro della rendicontazione al servizio")
class InoltroRendicontazioneIntegrazioneTest {

    static final String PASSWORD_IMPOSTAZIONI = "impostazioni-inoltro-42";
    private static final String MODULO = "/api/monitoraggio/schede/modulo";
    private static final String SCHEDE = "/api/monitoraggio/schede";
    private static final String TRIMESTRI = "/api/monitoraggio/trimestri";
    private static final String PRONTEZZA = "/actuator/health/readiness";
    private static final String TRACCIA = "4bf92f3577b34da6a3ce929d0e0e4736";

    private static final WireMockServer SERVIZIO = new WireMockServer(options().dynamicPort());

    static {
        SERVIZIO.start();
    }

    @DynamicPropertySource
    static void servizio(DynamicPropertyRegistry proprieta) {
        proprieta.add("picus.rendicontazione.url", SERVIZIO::baseUrl);
    }

    @AfterAll
    static void fermaServizio() {
        SERVIZIO.stop();
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private InoltroRendicontazione inoltro;

    private DatiSintetici dati;
    private UUID banco;
    private UUID operatore;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco");
        operatore = dati.operatore("Marco Esposito", "INTERNO_BANCO", "napoli", false);
        SERVIZIO.resetAll();
        inoltro.richiudiInterruttore();
    }

    @AfterEach
    void pulisci() {
        inoltro.richiudiInterruttore();
        dati.svuota();
    }

    @Test
    @DisplayName("Al servizio arrivano il token e la traccia, non i cookie né le intestazioni interne; al browser solo le intestazioni ammesse")
    void intestazioni() throws Exception {
        SERVIZIO.stubFor(get(urlEqualTo(MODULO)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withHeader("Set-Cookie", "INTERNO=1")
                .withHeader("X-Interna", "segreta")
                .withBody("{\"tipo\":\"OPERATORE\",\"anagraficaDisponibile\":true}")));

        MockHttpServletResponse risposta = mvc.perform(MockMvcRequestBuilders.get(MODULO)
                        .with(user(operatore.toString()).roles("OPERATORE"))
                        .header("Cookie", "SESSION=sessione-del-browser")
                        .header("Authorization", "Basic dXRlbnRlOnBhc3N3b3Jk")
                        .header("X-Picus-Ruolo", "BANCO")
                        .header("X-Request-Id", "richiesta-42")
                        .header("traceparent", "00-" + TRACCIA + "-00f067aa0ba902b7-01")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("OPERATORE"))
                .andExpect(jsonPath("$.anagraficaDisponibile").value(true))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(header().doesNotExist("X-Interna"))
                .andReturn().getResponse();
        assertThat(risposta.getContentType()).startsWith("application/json");

        LoggedRequest ricevuta = unica();
        assertThat(ricevuta.getHeader("Authorization")).isEqualTo("Bearer token-OPERATORE-" + operatore);
        assertThat(ricevuta.containsHeader("Cookie")).isFalse();
        assertThat(ricevuta.containsHeader("X-Picus-Ruolo")).isFalse();
        assertThat(ricevuta.getHeader("X-Request-Id")).isEqualTo("richiesta-42");
        assertThat(ricevuta.getHeader("traceparent")).startsWith("00-" + TRACCIA + "-")
                .doesNotContain("00f067aa0ba902b7");
    }

    @Test
    @DisplayName("Senza traccia né identificativo il gateway ne crea di nuovi")
    void tracciaNuova() throws Exception {
        SERVIZIO.stubFor(get(urlEqualTo(TRIMESTRI)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("[]")));

        mvc.perform(MockMvcRequestBuilders.get(TRIMESTRI).with(user(banco.toString()).roles("BANCO"))
                        .header("X-Request-Id", "non valido con spazi"))
                .andExpect(status().isOk());

        LoggedRequest ricevuta = unica();
        assertThat(ricevuta.getHeader("traceparent")).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01");
        assertThat(ricevuta.getHeader("X-Request-Id")).matches("[0-9a-f-]{36}");
        assertThat(ricevuta.getHeader("Authorization")).isEqualTo("Bearer token-BANCO-" + banco);
    }

    @Test
    @DisplayName("L'invio passa con il suo corpo, il Location diventa di PICUS e il registro annota l'esito del servizio")
    void invioConRegistro() throws Exception {
        UUID scheda = UUID.randomUUID();
        String corpo = "{\"anno\":2026,\"trimestre\":3,\"valori\":{\"ascolti\":4}}";
        SERVIZIO.stubFor(post(urlEqualTo(SCHEDE)).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withHeader("Location", SERVIZIO.baseUrl() + SCHEDE + "/" + scheda)
                .withBody("{\"id\":\"" + scheda + "\"}")));

        mvc.perform(MockMvcRequestBuilders.post(SCHEDE).with(user(operatore.toString()).roles("OPERATORE"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", SCHEDE + "/" + scheda))
                .andExpect(jsonPath("$.id").value(scheda.toString()));

        SERVIZIO.verify(postRequestedFor(urlEqualTo(SCHEDE))
                .withHeader("Content-Type", matching("application/json.*"))
                .withHeader("X-XSRF-TOKEN", absent())
                .withRequestBody(equalToJson(corpo)));
        assertThat(registro("SCHEDA_INVIO")).containsExactly("RIUSCITA");
    }

    @Test
    @DisplayName("Il conflitto del servizio arriva al browser com'è, e il registro lo annota come conflitto")
    void conflitto() throws Exception {
        String errore = "{\"codice\":\"CONFLITTO\",\"messaggio\":\"Hai già inviato la scheda.\","
                + "\"campi\":{},\"schedaRegistrata\":{\"id\":\"" + UUID.randomUUID() + "\"}}";
        SERVIZIO.stubFor(post(urlEqualTo(SCHEDE)).willReturn(aResponse().withStatus(409)
                .withHeader("Content-Type", "application/json").withBody(errore)));

        mvc.perform(MockMvcRequestBuilders.post(SCHEDE).with(user(operatore.toString()).roles("OPERATORE"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(content().json(errore));
        assertThat(registro("SCHEDA_INVIO")).containsExactly("CONFLITTO");
    }

    @Test
    @DisplayName("Un errore del servizio con Retry-After arriva com'è e non conta per l'interruttore")
    void erroreDelServizio() throws Exception {
        String errore = "{\"messaggio\":\"I dati anagrafici non sono disponibili in questo momento: riprova tra"
                + " qualche minuto.\"}";
        SERVIZIO.stubFor(post(urlEqualTo(SCHEDE)).willReturn(aResponse().withStatus(503)
                .withHeader("Content-Type", "application/json").withHeader("Retry-After", "60").withBody(errore)));

        for (int i = 0; i < 20; i++) {
            mvc.perform(MockMvcRequestBuilders.post(SCHEDE).with(user(operatore.toString()).roles("OPERATORE"))
                            .with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string("Retry-After", "60"))
                    .andExpect(content().json(errore));
        }
        assertThat(inoltro.statoInterruttore()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("Un file grande arriva intero, con il suo nome, anche oltre l'attesa delle risposte normali")
    void esportazioneIntera() throws Exception {
        byte[] zip = new byte[4 * 1024 * 1024 + 17];
        new Random(42).nextBytes(zip);
        String percorso = TRIMESTRI + "/2026/3/schede.zip";
        String disposizione = "attachment; filename=\"schede-2026-T3.zip\"";
        SERVIZIO.stubFor(get(urlEqualTo(percorso)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/zip")
                .withHeader("Content-Disposition", disposizione)
                .withFixedDelay(1_500)
                .withBody(zip)));

        MockHttpServletResponse risposta = mvc.perform(MockMvcRequestBuilders.get(percorso)
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", disposizione))
                .andReturn().getResponse();
        assertThat(risposta.getContentType()).isEqualTo("application/zip");
        assertThat(risposta.getContentAsByteArray()).isEqualTo(zip);
    }

    @Test
    @DisplayName("HEAD dell'esportazione e PUT della rettifica arrivano al servizio con il loro metodo, il PUT con il corpo")
    void headEPut() throws Exception {
        String esportazione = TRIMESTRI + "/2026/3/schede.zip";
        SERVIZIO.stubFor(any(urlEqualTo(esportazione)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/zip")));
        UUID scheda = UUID.randomUUID();
        String corpo = "{\"numeroVersione\":1,\"valori\":{\"ore\":12}}";
        SERVIZIO.stubFor(put(urlEqualTo(SCHEDE + "/" + scheda)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("{\"id\":\"" + scheda + "\"}")));

        MockHttpServletResponse testa = mvc.perform(MockMvcRequestBuilders.head(esportazione)
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(testa.getContentType()).isEqualTo("application/zip");
        assertThat(testa.getContentAsByteArray()).isEmpty();
        mvc.perform(MockMvcRequestBuilders.put(SCHEDE + "/" + scheda)
                        .with(user(operatore.toString()).roles("OPERATORE")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(scheda.toString()));

        SERVIZIO.verify(1, RequestPatternBuilder.newRequestPattern(RequestMethod.HEAD, urlEqualTo(esportazione)));
        SERVIZIO.verify(0, getRequestedFor(urlEqualTo(esportazione)));
        SERVIZIO.verify(putRequestedFor(urlEqualTo(SCHEDE + "/" + scheda)).withRequestBody(equalToJson(corpo)));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"DELETE", "PATCH"})
    @DisplayName("DELETE e PATCH non arrivano al servizio: PICUS risponde 405 con i metodi del contratto")
    void metodoNonInoltrato(String metodo) throws Exception {
        SERVIZIO.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(200)));

        MockHttpServletResponse risposta = mvc.perform(MockMvcRequestBuilders
                        .request(HttpMethod.valueOf(metodo), TRIMESTRI + "/2026/3")
                        .with(user(banco.toString()).roles("BANCO")).with(csrf()))
                .andExpect(status().isMethodNotAllowed())
                .andReturn().getResponse();

        assertThat(ammessi(risposta)).containsExactlyInAnyOrder("GET", "HEAD", "POST", "PUT");
        SERVIZIO.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("OPTIONS non arriva al servizio: PICUS elenca da sé i metodi del contratto")
    void opzioniNonInoltrate() throws Exception {
        SERVIZIO.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(200)));

        MockHttpServletResponse risposta = mvc.perform(MockMvcRequestBuilders.options(TRIMESTRI + "/2026/3")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andReturn().getResponse();

        assertThat(ammessi(risposta)).containsExactlyInAnyOrder("GET", "HEAD", "POST", "PUT", "OPTIONS");
        assertThat(risposta.getContentAsByteArray()).isEmpty();
        SERVIZIO.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("Un servizio lento diventa un 503 con il messaggio del contratto e Retry-After 30")
    void servizioLento() throws Exception {
        SERVIZIO.stubFor(get(urlEqualTo(TRIMESTRI)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("[]").withFixedDelay(2_500)));

        nonDisponibile(banco, "BANCO", TRIMESTRI);
    }

    @Test
    @DisplayName("Una connessione caduta o un servizio spento diventano un 503")
    void servizioCaduto() throws Exception {
        SERVIZIO.stubFor(get(urlEqualTo(TRIMESTRI)).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        nonDisponibile(banco, "BANCO", TRIMESTRI);

        SERVIZIO.stubFor(get(urlEqualTo(MODULO)).willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE)));
        nonDisponibile(operatore, "OPERATORE", MODULO);
    }

    @Test
    @DisplayName("Dopo 20 errori su 20 l'interruttore si apre e PICUS risponde 503 senza chiamare il servizio")
    void interruttoreAperto() throws Exception {
        SERVIZIO.stubFor(get(urlEqualTo(TRIMESTRI)).willReturn(aResponse().withStatus(500)
                .withHeader("Content-Type", "application/json").withBody("{\"messaggio\":\"Errore\"}")));

        for (int i = 0; i < 20; i++) {
            mvc.perform(MockMvcRequestBuilders.get(TRIMESTRI).with(user(banco.toString()).roles("BANCO")))
                    .andExpect(status().isInternalServerError());
        }
        assertThat(inoltro.statoInterruttore()).isEqualTo(CircuitBreaker.State.OPEN);

        nonDisponibile(banco, "BANCO", TRIMESTRI);
        SERVIZIO.verify(20, getRequestedFor(urlEqualTo(TRIMESTRI)));
    }

    @Test
    @DisplayName("Un 401 del servizio (token interno rifiutato) arriva al browser come il 401 di PICUS, a corpo vuoto")
    void tokenRifiutatoDalServizio() throws Exception {
        SERVIZIO.stubFor(get(urlEqualTo(MODULO)).willReturn(aResponse().withStatus(401)
                .withHeader("Content-Type", "application/json")
                .withHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"")
                .withBody("{\"codice\":\"NON_AUTENTICATO\",\"messaggio\":\"Token non valido\"}")));

        MockHttpServletResponse risposta = mvc.perform(MockMvcRequestBuilders.get(MODULO)
                        .with(user(operatore.toString()).roles("OPERATORE")))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("WWW-Authenticate"))
                .andReturn().getResponse();
        assertThat(risposta.getContentAsByteArray()).isEmpty();
        assertThat(inoltro.statoInterruttore()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("Un account revocato riceve 401 e la richiesta non arriva al servizio")
    void accountRevocato() throws Exception {
        SERVIZIO.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(200)));
        dati.impostaStatoAccount(operatore, "REVOCATO");

        mvc.perform(MockMvcRequestBuilders.get(MODULO).with(user(operatore.toString()).roles("OPERATORE")))
                .andExpect(status().isUnauthorized());
        mvc.perform(MockMvcRequestBuilders.post(SCHEDE).with(user(operatore.toString()).roles("OPERATORE"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());

        SERVIZIO.verify(0, anyRequestedFor(anyUrl()));
        assertThat(registro("SCHEDA_INVIO")).containsExactly("NEGATA");
    }

    @Test
    @DisplayName("Le regole sulle rettifiche restano del solo Banco con le impostazioni sbloccate: il servizio non le vede")
    void impostazioniBloccate() throws Exception {
        SERVIZIO.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(200)));

        mvc.perform(MockMvcRequestBuilders.get("/api/monitoraggio/configurazione-schede")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codice").value(SbloccoImpostazioni.CODICE_BLOCCATE));
        mvc.perform(MockMvcRequestBuilders.put("/api/monitoraggio/configurazione-opt")
                        .with(user(banco.toString()).roles("BANCO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"correzioniAbilitate\": true, \"versioneRecord\": 0}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codice").value(SbloccoImpostazioni.CODICE_BLOCCATE));
        mvc.perform(MockMvcRequestBuilders.get("/api/monitoraggio/configurazione-opt")
                        .with(user(operatore.toString()).roles("OPERATORE")))
                .andExpect(status().isForbidden());
        mvc.perform(MockMvcRequestBuilders.get(TRIMESTRI).with(user(operatore.toString()).roles("OPERATORE")))
                .andExpect(status().isForbidden());

        SERVIZIO.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("Senza sessione PICUS risponde 401 e il servizio non riceve nulla")
    void senzaSessione() throws Exception {
        SERVIZIO.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(200)));

        mvc.perform(MockMvcRequestBuilders.get(MODULO)).andExpect(status().isUnauthorized());

        SERVIZIO.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("Con il servizio giù l'healthcheck di PICUS resta UP; la sonda dice 503, poi 429 senza broker")
    void saluteESonda() throws Exception {
        SERVIZIO.stubFor(get(urlPathEqualTo(PRONTEZZA)).willReturn(aResponse().withStatus(503)));

        mvc.perform(MockMvcRequestBuilders.get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(MockMvcRequestBuilders.get(SondaRendicontazione.PERCORSO))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"));

        SERVIZIO.stubFor(get(urlPathEqualTo(PRONTEZZA)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("{\"status\":\"UP\"}")));
        mvc.perform(MockMvcRequestBuilders.get(SondaRendicontazione.PERCORSO))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value("DEGRADATO"));

        SERVIZIO.stubFor(get(urlPathEqualTo(PRONTEZZA))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        mvc.perform(MockMvcRequestBuilders.get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(MockMvcRequestBuilders.get(SondaRendicontazione.PERCORSO))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    @DisplayName("Moduli e caricamenti ricevono 415 e non arrivano al servizio: l'interruttore resta chiuso per tutti")
    void soloScrittureJson() throws Exception {
        SERVIZIO.stubFor(get(urlEqualTo(MODULO)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("{}")));
        var chi = user(operatore.toString()).roles("OPERATORE");
        for (int i = 0; i < 20; i++) {
            mvc.perform(MockMvcRequestBuilders.put(SCHEDE + "/" + UUID.randomUUID()).with(chi).with(csrf())
                            .contentType(MediaType.APPLICATION_FORM_URLENCODED).content("campo=valore"))
                    .andExpect(status().isUnsupportedMediaType())
                    .andExpect(jsonPath("$.codice").value("UNSUPPORTED_MEDIA_TYPE"));
            mvc.perform(MockMvcRequestBuilders.multipart(SCHEDE).file("file", new byte[] {1, 2, 3})
                            .with(chi).with(csrf().asHeader()))
                    .andExpect(status().isUnsupportedMediaType());
        }

        assertThat(SERVIZIO.getAllServeEvents()).isEmpty();
        assertThat(inoltro.statoInterruttore()).isEqualTo(CircuitBreaker.State.CLOSED);
        mvc.perform(MockMvcRequestBuilders.get(MODULO).with(chi))
                .andExpect(status().isOk());
    }

    private void nonDisponibile(UUID account, String ruolo, String percorso) throws Exception {
        mvc.perform(MockMvcRequestBuilders.get(percorso).with(user(account.toString()).roles(ruolo)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.messaggio").value(RendicontazioneNonDisponibileException.MESSAGGIO));
    }

    private static java.util.List<String> ammessi(MockHttpServletResponse risposta) {
        String allow = risposta.getHeader("Allow");
        assertThat(allow).as("intestazione Allow").isNotBlank();
        return Arrays.stream(allow.split(",")).map(String::strip).toList();
    }

    private LoggedRequest unica() {
        var ricevute = SERVIZIO.findAll(anyRequestedFor(anyUrl()));
        assertThat(ricevute).hasSize(1);
        return ricevute.getFirst();
    }

    private java.util.List<String> registro(String operazione) {
        return jdbc.queryForList("select esito from registro_operazioni where operazione = ? order by id",
                String.class, operazione);
    }

    /** Token riconoscibili al posto di quelli firmati: il servizio finto non li verifica. */
    @TestConfiguration
    static class TokenDiProva {

        @Bean
        @Primary
        TokenInterni tokenDiProva() {
            return (accountId, ruolo) -> "token-" + ruolo + "-" + accountId;
        }
    }
}
