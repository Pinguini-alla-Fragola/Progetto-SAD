package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * #257 da capo a fondo: invio via HTTP, servizio di riconoscimento simulato sulla rete locale, PostgreSQL 17 in
 * Docker. Il database riceve solo il testo oscurato; se il servizio non risponde non nasce nessuna richiesta.
 */
@IntegrazionePostgresql
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Invio con la descrizione oscurata su PostgreSQL (#257)")
class InvioConOscuramentoPostgresTest {

    private static final String DESCRIZIONE = "La misura serve a Mario Rossi per il trasporto, tel. 333 1234567";
    private static final String RISPOSTA = """
            {"segments":[{"t":"La misura serve a "},{"label":"FULLNAME","ph":"[FULLNAME_1]","src":"modello"},
            {"t":" per il trasporto, tel. 333 1234567"}],"mapping":{}}""";
    private static final AtomicReference<String> CORPO = new AtomicReference<>(RISPOSTA);
    private static final AtomicInteger STATO = new AtomicInteger(200);
    private static final AtomicReference<String> RICEVUTO = new AtomicReference<>();
    private static final HttpServer SERVIZIO = avviaServizio();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private long m01;
    private UUID titolare;

    private static HttpServer avviaServizio() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/analyze", InvioConOscuramentoPostgresTest::rispondi);
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void rispondi(HttpExchange scambio) throws IOException {
        RICEVUTO.set(new String(scambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        byte[] corpo = CORPO.get().getBytes(StandardCharsets.UTF_8);
        scambio.getResponseHeaders().add("Content-Type", "application/json");
        scambio.sendResponseHeaders(STATO.get(), corpo.length);
        try (var uscita = scambio.getResponseBody()) {
            uscita.write(corpo);
        }
    }

    @DynamicPropertySource
    static void indirizzoDelServizio(DynamicPropertyRegistry proprieta) {
        proprieta.add("picus.oscuramento.url",
                () -> "http://127.0.0.1:" + SERVIZIO.getAddress().getPort());
    }

    @AfterAll
    static void fermaServizio() {
        SERVIZIO.stop(0);
    }

    @BeforeEach
    void prepara() {
        CORPO.set(RISPOSTA);
        STATO.set(200);
        RICEVUTO.set(null);
        var dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        titolare = dati.opt("OPT titolare", "napoli");
    }

    private ResultActions invia(String descrizione, String riferimento) throws Exception {
        var richiesta = post("/api/richieste").contentType(MediaType.APPLICATION_JSON)
                .content("{\"misuraId\":" + m01 + ",\"tipoDestinatario\":\"PERSONA\",\"comuneCodice\":\"napoli\","
                        + "\"description\":\"" + descrizione + "\"}")
                .with(user(titolare.toString()).roles("OPT")).with(csrf());
        return mvc.perform(riferimento == null ? richiesta : richiesta.header("Idempotency-Key", riferimento));
    }

    private int righe() {
        return jdbc.queryForObject("select count(*) from richieste", Integer.class);
    }

    private int occorrenze(String valore) {
        return jdbc.queryForObject("select count(*) from richieste where description like ?", Integer.class,
                "%" + valore + "%");
    }

    @Test
    @DisplayName("Salva e mostra nel dettaglio solo la descrizione oscurata")
    void salvaLaDescrizioneOscurata(CapturedOutput log) throws Exception {
        String corpo = invia("  " + DESCRIZIONE + "  ", null)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(corpo, "$.id"));

        String attesa = "La misura serve a [Persona 1] per il trasporto, tel. [Telefono 1]";
        assertThat(jdbc.queryForObject("select description from richieste where id = ?", String.class, id))
                .isEqualTo(attesa);
        mvc.perform(get("/api/richieste/{id}", id).with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value(attesa));
        assertThat(RICEVUTO.get()).contains("\"text\":\"" + DESCRIZIONE + "\"", "\"include_mapping\":false");
        assertThat(occorrenze("Mario")).isZero();
        assertThat(occorrenze("1234567")).isZero();
        assertThat(log.getAll()).doesNotContain("Mario", "1234567");
    }

    @Test
    @DisplayName("Lo stesso invio ripetuto con lo stesso riferimento restituisce la stessa richiesta")
    void idempotenza() throws Exception {
        String riferimento = UUID.randomUUID().toString();

        String primo = invia(DESCRIZIONE, riferimento).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String ritento = invia(DESCRIZIONE, riferimento).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();

        assertThat((String) JsonPath.read(ritento, "$.id")).isEqualTo(JsonPath.read(primo, "$.id"));
        assertThat(righe()).isEqualTo(1);
    }

    @Test
    @DisplayName("Servizio in errore: 503, nessuna richiesta e nessun testo nel log")
    void servizioInErrore(CapturedOutput log) throws Exception {
        STATO.set(503);
        CORPO.set("{\"error\":\"loading\"}");

        invia(DESCRIZIONE, null)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codice").value("RICHIESTA_NON_REGISTRATA"))
                .andExpect(jsonPath("$.campi").isEmpty())
                .andExpect(jsonPath("$.messaggio").value(
                        "Non riusciamo a inviare la richiesta in questo momento: riprova tra qualche minuto"));

        assertThat(righe()).isZero();
        assertThat(log.getAll()).contains("risposta HTTP 503").doesNotContain("Mario", "1234567");
    }

    @Test
    @DisplayName("Risposta incoerente: 503 e nessuna richiesta")
    void rispostaIncoerente() throws Exception {
        CORPO.set("{\"segments\":[{\"t\":\"Altro testo \"},{\"label\":\"FULLNAME\",\"ph\":\"[FULLNAME_1]\"}]}");

        invia(DESCRIZIONE, UUID.randomUUID().toString()).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codice").value("RICHIESTA_NON_REGISTRATA"));

        assertThat(righe()).isZero();
    }

    @Test
    @DisplayName("Ritento dopo una risposta persa con il servizio spento: 503 generico, la richiesta resta una")
    void ritentoGiaRegistrato() throws Exception {
        String riferimento = UUID.randomUUID().toString();
        invia(DESCRIZIONE, riferimento).andExpect(status().isCreated());
        STATO.set(503);
        CORPO.set("{\"error\":\"loading\"}");

        invia(DESCRIZIONE, riferimento)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codice").value("SERVICE_UNAVAILABLE"));
        invia(DESCRIZIONE, UUID.randomUUID().toString())
                .andExpect(jsonPath("$.codice").value("RICHIESTA_NON_REGISTRATA"));

        assertThat(righe()).isEqualTo(1);
    }

    @Test
    @DisplayName("Senza descrizione il servizio non è chiamato")
    void senzaDescrizione() throws Exception {
        mvc.perform(post("/api/richieste").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"misuraId\":" + m01 + ",\"tipoDestinatario\":\"NUCLEO\",\"comuneCodice\":\"napoli\"}")
                        .with(user(titolare.toString()).roles("OPT")).with(csrf()))
                .andExpect(status().isCreated());

        assertThat(RICEVUTO.get()).isNull();
        assertThat(righe()).isEqualTo(1);
    }
}
