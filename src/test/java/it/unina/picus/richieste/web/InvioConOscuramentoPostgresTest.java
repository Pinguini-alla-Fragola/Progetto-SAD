package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.web.servlet.MvcResult;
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
    private static final AtomicInteger STATO_SALUTE = new AtomicInteger(200);
    private static final AtomicReference<String> RICEVUTO = new AtomicReference<>();
    private static final HttpServer SERVIZIO = avviaServizio();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;

    private long m01;
    private UUID titolare;
    private UUID banco;

    private static HttpServer avviaServizio() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/analyze", InvioConOscuramentoPostgresTest::rispondi);
            server.createContext("/health", scambio -> {
                scambio.sendResponseHeaders(STATO_SALUTE.get(), -1);
                scambio.close();
            });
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
        STATO_SALUTE.set(200);
        RICEVUTO.set(null);
        oscuramentoIniziale();
        var dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        titolare = dati.opt("OPT titolare", "napoli");
        banco = dati.banco("Banco");
    }

    /** L'impostazione è un'unica riga condivisa con gli altri test: torna sempre a quella della migrazione. */
    @AfterEach
    void oscuramentoIniziale() {
        jdbc.update("""
                update richieste_impostazioni_privacy
                set oscuramento_attivo = true, versione_record = 0, aggiornata_il = null, aggiornata_da = null
                """);
    }

    private ResultActions privacy(String ruolo, UUID account, String corpo) throws Exception {
        var utente = user(account.toString()).roles(ruolo);
        return mvc.perform(corpo == null
                ? get("/api/richieste/privacy").with(utente)
                : put("/api/richieste/privacy").contentType(MediaType.APPLICATION_JSON).content(corpo)
                        .with(utente).with(csrf()));
    }

    private ResultActions modulo() throws Exception {
        return mvc.perform(get("/api/richieste/modulo").with(user(titolare.toString()).roles("OPT")));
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
    @DisplayName("Corpo JSON null dal servizio: 503 previsto e nessuna richiesta")
    void rispostaNull() throws Exception {
        CORPO.set("null");

        invia(DESCRIZIONE, UUID.randomUUID().toString()).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codice").value("RICHIESTA_NON_REGISTRATA"));

        assertThat(righe()).isZero();
    }

    @Test
    @DisplayName("Due descrizioni diverse con lo stesso testo oscurato e lo stesso riferimento sono in conflitto")
    void stessoTestoOscuratoDaDescrizioniDiverse() throws Exception {
        String riferimento = UUID.randomUUID().toString();
        String primo = invia(DESCRIZIONE, riferimento).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        invia(DESCRIZIONE.replace("Mario Rossi", "Anna Bianchi"), riferimento).andExpect(status().isConflict());
        String ritento = invia(DESCRIZIONE, riferimento).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();

        assertThat((String) JsonPath.read(ritento, "$.id")).isEqualTo(JsonPath.read(primo, "$.id"));
        assertThat(righe()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select octet_length(impronta_descrizione) from richieste", Integer.class))
                .isEqualTo(32);
    }

    @Test
    @DisplayName("Il ritento della stessa descrizione resta lo stesso invio anche se l'oscuramento cambia")
    void stessaDescrizioneOscurataInModoDiverso() throws Exception {
        String riferimento = UUID.randomUUID().toString();
        invia(DESCRIZIONE, riferimento).andExpect(status().isCreated());
        CORPO.set("{\"segments\":[{\"t\":\"" + DESCRIZIONE + "\"}]}");

        invia(DESCRIZIONE, riferimento).andExpect(status().is2xxSuccessful());

        assertThat(righe()).isEqualTo(1);
    }

    @Test
    @DisplayName("Il rifiuto certo attende l'invio in corso con lo stesso riferimento e non lo dichiara non registrato")
    void rifiutoDuranteUnaRegistrazioneInCorso() throws Exception {
        String riferimento = UUID.randomUUID().toString();
        CompletableFuture<MvcResult> primo = null;
        CompletableFuture<MvcResult> secondo = null;
        try (Connection misuraBloccata = dataSource.getConnection()) {
            // Il primo invio entra nella registrazione e si ferma sul lock della misura, prima del commit.
            misuraBloccata.setAutoCommit(false);
            int pid = bloccaMisura(misuraBloccata);
            primo = inBackground(() -> invia(DESCRIZIONE, riferimento).andReturn());
            attendi("select count(*) from pg_stat_activity where ? = any(pg_blocking_pids(pid))", pid);

            STATO.set(503);
            secondo = inBackground(() -> invia(DESCRIZIONE, riferimento).andReturn());
            attendi("select count(*) from pg_stat_activity where wait_event_type = 'Lock' and wait_event = 'advisory'");
            assertThat(secondo).as("il rifiuto aspetta la fine del primo invio").isNotDone();
            misuraBloccata.rollback();
        } finally {
            // Anche se un controllo fallisce, i due invii finiscono prima del test successivo.
            CompletableFuture.allOf(Stream.of(primo, secondo).filter(Objects::nonNull)
                    .toArray(CompletableFuture[]::new)).exceptionally(errore -> null).get(15, TimeUnit.SECONDS);
        }

        assertThat(primo.get().getResponse().getStatus()).isEqualTo(201);
        var rifiuto = secondo.get().getResponse();
        assertThat(rifiuto.getStatus()).isEqualTo(503);
        assertThat((String) JsonPath.read(rifiuto.getContentAsString(), "$.codice")).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(righe()).isEqualTo(1);
    }

    @Test
    @DisplayName("Dopo il rifiuto certo un invio con lo stesso riferimento non registra più la richiesta")
    void riferimentoChiusoDalRifiuto() throws Exception {
        String riferimento = UUID.randomUUID().toString();
        STATO.set(503);
        invia(DESCRIZIONE, riferimento).andExpect(jsonPath("$.codice").value("RICHIESTA_NON_REGISTRATA"));

        // Il primo tentativo, con l'oscuramento più lento, arriva alla registrazione dopo il rifiuto del secondo.
        STATO.set(200);
        CORPO.set(RISPOSTA);
        invia(DESCRIZIONE, riferimento).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codice").value("RICHIESTA_NON_REGISTRATA"));
        assertThat(righe()).isZero();

        invia(DESCRIZIONE, UUID.randomUUID().toString()).andExpect(status().isCreated());
        assertThat(righe()).isEqualTo(1);
    }

    @Test
    @DisplayName("Oscuramento riattivato mentre un invio in chiaro aspetta di inserire il testo: lo salva oscurato")
    void riattivazioneDuranteUnInvioInChiaro(CapturedOutput log) throws Exception {
        privacy("BANCO", banco, "{\"oscuramentoAttivo\":false,\"versioneRecord\":0}").andExpect(status().isOk());
        String riferimento = UUID.randomUUID().toString();
        CompletableFuture<MvcResult> invio = null;
        try (Connection misuraBloccata = dataSource.getConnection()) {
            // L'invio ha letto l'oscuramento disattivato e si ferma sul lock della misura, prima di inserire il testo.
            misuraBloccata.setAutoCommit(false);
            int pid = bloccaMisura(misuraBloccata);
            invio = inBackground(() -> invia(DESCRIZIONE, riferimento).andReturn());
            attendi("select count(*) from pg_stat_activity where ? = any(pg_blocking_pids(pid))", pid);

            privacy("BANCO", banco, "{\"oscuramentoAttivo\":true,\"versioneRecord\":1}").andExpect(status().isOk());
            assertThat(invio).as("l'invio è ancora fermo prima dell'inserimento").isNotDone();
            misuraBloccata.rollback();
        } finally {
            if (invio != null) {
                invio.exceptionally(errore -> null).get(15, TimeUnit.SECONDS);
            }
        }

        var risposta = invio.get().getResponse();
        assertThat(risposta.getStatus()).isEqualTo(201);
        assertThat(jdbc.queryForObject("select description from richieste", String.class))
                .isEqualTo("La misura serve a [Persona 1] per il trasporto, tel. [Telefono 1]");
        assertThat(RICEVUTO.get()).contains(DESCRIZIONE);
        assertThat(occorrenze("Mario")).isZero();
        assertThat(log.getAll()).contains("Oscuramento riattivato durante un invio").doesNotContain("Mario", "1234567");

        String ritento = invia(DESCRIZIONE, riferimento).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(ritento, "$.id"))
                .isEqualTo(JsonPath.read(risposta.getContentAsString(), "$.id"));
        assertThat(righe()).isEqualTo(1);
    }

    @Test
    @DisplayName("Richiesta senza impronta, di prima della V50: stesso ID al ritento identico, 409 se il testo cambia")
    void ritentoDiUnaRichiestaSenzaImpronta() throws Exception {
        privacy("BANCO", banco, "{\"oscuramentoAttivo\":false,\"versioneRecord\":0}").andExpect(status().isOk());
        String riferimento = UUID.randomUUID().toString();
        String primo = invia(DESCRIZIONE, riferimento).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        // Prima della V50 la descrizione si salvava come scritta, senza impronta.
        jdbc.update("update richieste set impronta_descrizione = null");
        privacy("BANCO", banco, "{\"oscuramentoAttivo\":true,\"versioneRecord\":1}").andExpect(status().isOk());

        String ritento = invia("  " + DESCRIZIONE + "  ", riferimento).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(ritento, "$.id")).isEqualTo(JsonPath.read(primo, "$.id"));
        assertThat(RICEVUTO.get()).as("il ritento passa comunque dall'oscuramento").contains(DESCRIZIONE);

        invia(DESCRIZIONE.replace("Mario Rossi", "Anna Bianchi"), riferimento).andExpect(status().isConflict());
        assertThat(righe()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select description from richieste", String.class)).isEqualTo(DESCRIZIONE);
    }

    private int bloccaMisura(Connection connessione) throws Exception {
        try (var blocco = connessione.prepareStatement("select id from catalogo_misure where id = ? for update");
                var processo = connessione.prepareStatement("select pg_backend_pid()")) {
            blocco.setLong(1, m01);
            blocco.executeQuery().close();
            try (var risultato = processo.executeQuery()) {
                risultato.next();
                return risultato.getInt(1);
            }
        }
    }

    private interface InvioInBackground {
        MvcResult esegui() throws Exception;
    }

    private static CompletableFuture<MvcResult> inBackground(InvioInBackground invio) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return invio.esegui();
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        });
    }

    /** Attende che la query conti almeno un processo del database in attesa di un lock. */
    private void attendi(String conteggio, Object... argomenti) throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (jdbc.queryForObject(conteggio, Integer.class, argomenti) < 1) {
            assertThat(System.nanoTime()).as("processo in attesa: %s", conteggio).isLessThan(limite);
            Thread.sleep(20);
        }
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

    @Test
    @DisplayName("Il Banco legge e cambia l'impostazione della privacy solo dalla revisione letta")
    void impostazioneDelBanco() throws Exception {
        privacy("BANCO", banco, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.oscuramentoAttivo").value(true))
                .andExpect(jsonPath("$.servizioDisponibile").value(true))
                .andExpect(jsonPath("$.versioneRecord").value(0))
                .andExpect(jsonPath("$.aggiornataIl").doesNotExist());

        privacy("BANCO", banco, "{\"oscuramentoAttivo\":false,\"versioneRecord\":0}").andExpect(status().isOk())
                .andExpect(jsonPath("$.oscuramentoAttivo").value(false))
                .andExpect(jsonPath("$.versioneRecord").value(1))
                .andExpect(jsonPath("$.aggiornataIl").isString());
        assertThat(jdbc.queryForObject("select aggiornata_da from richieste_impostazioni_privacy", UUID.class))
                .isEqualTo(banco);

        privacy("BANCO", banco, "{\"oscuramentoAttivo\":true,\"versioneRecord\":0}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codice").value("CONFLICT"));
        assertThat(jdbc.queryForObject("select oscuramento_attivo from richieste_impostazioni_privacy",
                Boolean.class)).isFalse();
    }

    @Test
    @DisplayName("Impostazione riservata al Banco, stato del modulo riservato alla OPT, corpi non validi rifiutati")
    void accessiECorpi() throws Exception {
        privacy("OPT", titolare, null).andExpect(status().isForbidden());
        privacy("OPT", titolare, "{\"oscuramentoAttivo\":false,\"versioneRecord\":0}")
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/richieste/modulo").with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isForbidden());

        privacy("BANCO", banco, "{\"versioneRecord\":0}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.oscuramentoAttivo").isString());
        privacy("BANCO", banco, "{\"oscuramentoAttivo\":\"no\",\"versioneRecord\":0}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.oscuramentoAttivo").isString());
        privacy("BANCO", banco, "{\"oscuramentoAttivo\":false}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.versioneRecord").isString());
        privacy("BANCO", banco, "{\"oscuramentoAttivo\":false,\"versioneRecord\":-1}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.versioneRecord").isString());
        privacy("BANCO", banco, "{\"oscuramentoAttivo\":false,\"versioneRecord\":0,\"altro\":1}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.privacy").isString());
        assertThat(jdbc.queryForObject("select versione_record from richieste_impostazioni_privacy", Long.class))
                .isZero();
    }

    @Test
    @DisplayName("Con l'oscuramento attivo e il servizio giù la descrizione non è compilabile; spento, sì")
    void moduloPerLaOpt() throws Exception {
        modulo().andExpect(status().isOk()).andExpect(jsonPath("$.descrizioneCompilabile").value(true));

        STATO_SALUTE.set(503);
        modulo().andExpect(jsonPath("$.descrizioneCompilabile").value(false));
        privacy("BANCO", banco, null).andExpect(jsonPath("$.servizioDisponibile").value(false));

        privacy("BANCO", banco, "{\"oscuramentoAttivo\":false,\"versioneRecord\":0}").andExpect(status().isOk());
        modulo().andExpect(jsonPath("$.descrizioneCompilabile").value(true));
    }

    @Test
    @DisplayName("Con l'oscuramento disattivato la descrizione si salva come scritta, senza interrogare il servizio")
    void oscuramentoDisattivato() throws Exception {
        STATO.set(503);
        STATO_SALUTE.set(503);
        privacy("BANCO", banco, "{\"oscuramentoAttivo\":false,\"versioneRecord\":0}").andExpect(status().isOk());
        String riferimento = UUID.randomUUID().toString();

        String primo = invia(DESCRIZIONE, riferimento).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat(RICEVUTO.get()).isNull();
        assertThat(jdbc.queryForObject("select description from richieste", String.class)).isEqualTo(DESCRIZIONE);

        // Il ritento resta riconosciuto anche dopo che il Banco riattiva l'oscuramento.
        STATO.set(200);
        privacy("BANCO", banco, "{\"oscuramentoAttivo\":true,\"versioneRecord\":1}").andExpect(status().isOk());
        String ritento = invia(DESCRIZIONE, riferimento).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(ritento, "$.id")).isEqualTo(JsonPath.read(primo, "$.id"));
        assertThat(righe()).isEqualTo(1);
    }
}
