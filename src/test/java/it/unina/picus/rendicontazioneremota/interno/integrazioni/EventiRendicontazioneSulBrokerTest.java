package it.unina.picus.rendicontazioneremota.interno.integrazioni;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import com.github.tomakehurst.wiremock.WireMockServer;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.rendicontazioneremota.interno.applicazione.CodaEventi;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Dal broker agli avvisi e ai segnali, con RabbitMQ 4 vero: PICUS dichiara la sua coda con il dead-letter concordato,
 * un evento ripetuto produce un solo avviso, una busta illeggibile finisce in {@code picus.rendicontazione.dlq} e la
 * sonda segnala gli scartati come rallentamento. La sonda misura l'età del messaggio più vecchio non ancora gestito:
 * l'orologio di prova la fa avanzare senza aspettare i 2 minuti.
 */
@IntegrazionePostgresql
@Import(EventiRendicontazioneSulBrokerTest.Orologio.class)
@TestPropertySource(properties = {"picus.rendicontazione.remota=true", "picus.broker.controllo=PT1S"})
@DisplayName("Eventi della rendicontazione da RabbitMQ")
class EventiRendicontazioneSulBrokerTest {

    private static final Duration ATTESA = Duration.ofSeconds(30);
    private static final RabbitMQContainer BROKER = avvia();
    private static final WireMockServer SERVIZIO = new WireMockServer(options().dynamicPort());

    static {
        SERVIZIO.start();
        SERVIZIO.stubFor(get(urlPathEqualTo("/actuator/health/readiness")).willReturn(aResponse().withStatus(200)));
    }

    @DynamicPropertySource
    static void proprieta(DynamicPropertyRegistry proprieta) {
        proprieta.add("picus.broker.url", () -> "amqp://" + BROKER.getAdminUsername() + ":"
                + BROKER.getAdminPassword() + "@" + BROKER.getHost() + ":" + BROKER.getAmqpPort());
        proprieta.add("picus.rendicontazione.url", SERVIZIO::baseUrl);
    }

    @AfterAll
    static void ferma() {
        SERVIZIO.stop();
    }

    @Autowired
    private RabbitTemplate rabbit;
    @Autowired
    private AmqpAdmin amministrazione;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private RabbitListenerEndpointRegistry ascoltatori;
    @Autowired
    private OrologioDiProva orologio;
    @MockitoSpyBean
    private SegnalazioniApi segnalazioni;

    private DatiSintetici dati;
    private UUID banco;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco");
        amministrazione.purgeQueue(CodaEventi.SCARTATI, false);
    }

    @AfterEach
    void pulisci() {
        amministrazione.purgeQueue(CodaEventi.SCARTATI, false);
        dati.svuota();
    }

    @Test
    @DisplayName("Appena PICUS è avviato la coda esiste già, con il dead-letter concordato e i due legami")
    void codaDichiarataAllAvvio() throws Exception {
        String code = BROKER.execInContainer("rabbitmqctl", "-q", "list_queues", "name", "durable", "arguments")
                .getStdout();
        String coda = "(?m)^picus\\.rendicontazione\\s+true\\s+.*";
        assertThat(code).containsPattern(coda + "x-dead-letter-exchange.*picus\\.eventi\\.dlx")
                .containsPattern(coda + "x-dead-letter-routing-key.*picus\\.rendicontazione")
                .containsPattern("(?m)^picus\\.rendicontazione\\.dlq\\s+true");
        String legami = BROKER.execInContainer("rabbitmqctl", "-q", "list_bindings", "source_name",
                "destination_name", "routing_key").getStdout();
        assertThat(legami)
                .containsPattern("(?m)^picus\\.eventi\\s+picus\\.rendicontazione\\s+rendicontazione\\.#")
                .containsPattern("(?m)^picus\\.eventi\\.dlx\\s+picus\\.rendicontazione\\.dlq\\s+"
                        + "picus\\.rendicontazione\\s*$");
    }

    @Test
    @DisplayName("TrimestreCompletato consegnato due volte: un solo avviso al Banco")
    void trimestreCompletatoUnaVolta() {
        UUID id = UUID.randomUUID();
        String busta = busta(id, "TrimestreCompletato",
                "{\"anno\":2026,\"trimestre\":3,\"attesi\":3,\"ricevuti\":3,\"progressivo\":1}");
        pubblica("rendicontazione.TrimestreCompletato", id, busta);
        pubblica("rendicontazione.TrimestreCompletato", id, busta);

        attendi(() -> ricevuti(id) == 1 && avvisi() == 1);
        attendi(() -> pronti() == 0);
        assertThat(avvisi()).isOne();
        assertThat(jdbc.queryForObject("select destinatario_id from comunicazioni_avvisi_operativi", UUID.class))
                .isEqualTo(banco);
    }

    @Test
    @DisplayName("SchedaInviata e RegoleRettificaCambiate diventano i segnali del monitoraggio")
    void segnali() {
        UUID scheda = UUID.randomUUID();
        UUID autore = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        pubblica("rendicontazione.SchedaInviata", id, busta(id, "SchedaInviata", "{\"schedaId\":\"" + scheda
                + "\",\"autoreId\":\"" + autore + "\",\"tipo\":\"OPERATORE\",\"anno\":2026,\"trimestre\":3}"));
        UUID regole = UUID.randomUUID();
        pubblica("rendicontazione.RegoleRettificaCambiate", regole,
                busta(regole, "RegoleRettificaCambiate", "{\"tipo\":\"OPT\"}"));

        Destinatari bancoEAutore = Destinatari.ruolo(RuoloUtente.BANCO).e(Destinatari.account(autore));
        verify(segnalazioni, timeout(ATTESA.toMillis())).segnala(Argomento.MONITORAGGIO, scheda, bancoEAutore);
        verify(segnalazioni, timeout(ATTESA.toMillis()))
                .segnala(eq(Argomento.MONITORAGGIO), any(), eq(Destinatari.ruolo(RuoloUtente.OPT)));
        verify(segnalazioni, timeout(ATTESA.toMillis()))
                .segnala(eq(Argomento.IMPOSTAZIONI), any(), eq(Destinatari.ruolo(RuoloUtente.BANCO)));
    }

    @Test
    @DisplayName("Una busta illeggibile finisce tra gli scartati e la sonda passa a 429")
    void bustaIllegibile() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/actuator/rendicontazione")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        pubblica("rendicontazione.TrimestreCompletato", UUID.randomUUID(), "non è json");

        attendi(() -> scartati() == 1);
        assertThat(avvisi()).isZero();
        mvc.perform(MockMvcRequestBuilders.get("/actuator/rendicontazione")).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value("DEGRADATO"));
    }

    @Test
    @DisplayName("Coda che PICUS non legge: la sonda passa a 429 quando il messaggio ha 2 minuti e torna a 200 "
            + "quando il consumatore lo smaltisce")
    void codaBloccata() throws Exception {
        UUID id = UUID.randomUUID();
        ascoltatori.stop();
        try {
            pubblica("rendicontazione.SchedaInviata", id, scheda(id));
            attendi(() -> pronti() == 1);
            sonda(200);
            orologio.avanza(Duration.ofSeconds(119));
            sonda(200);
            orologio.avanza(Duration.ofSeconds(1));
            sonda(429);
        } finally {
            ascoltatori.start();
        }

        attendi(() -> ricevuti(id) == 1 && pronti() == 0);
        sonda(200);
    }

    @Test
    @DisplayName("Traffico continuo smaltito per 4 minuti: la sonda resta a 200")
    void trafficoContinuoSmaltito() throws Exception {
        for (int giro = 0; giro < 8; giro++) {
            UUID id = UUID.randomUUID();
            pubblica("rendicontazione.SchedaInviata", id, scheda(id));
            attendi(() -> ricevuti(id) == 1);
            orologio.avanza(Duration.ofSeconds(30));
            sonda(200);
        }
    }

    private void sonda(int codice) throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/actuator/rendicontazione")).andExpect(status().is(codice));
    }

    private static String scheda(UUID id) {
        return busta(id, "SchedaInviata", "{\"schedaId\":\"" + UUID.randomUUID() + "\",\"autoreId\":\""
                + UUID.randomUUID() + "\",\"tipo\":\"OPERATORE\",\"anno\":2026,\"trimestre\":3}");
    }

    private void pubblica(String chiave, UUID id, String corpo) {
        MessageProperties proprieta = new MessageProperties();
        proprieta.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        proprieta.setMessageId(id.toString());
        proprieta.setTimestamp(Date.from(orologio.instant()));
        rabbit.send("picus.eventi", chiave, new Message(corpo.getBytes(StandardCharsets.UTF_8), proprieta));
    }

    private static String busta(UUID id, String tipo, String dati) {
        return "{\"id\":\"" + id + "\",\"tipo\":\"" + tipo + "\",\"versioneSchema\":1,\"occorsoIl\":\""
                + Instant.now() + "\",\"dati\":" + dati + "}";
    }

    private long avvisi() {
        return jdbc.queryForObject("select count(*) from comunicazioni_avvisi_operativi", Long.class);
    }

    private long ricevuti(UUID id) {
        return jdbc.queryForObject("select count(*) from rendicontazione_messaggi_ricevuti where id = ?", Long.class,
                id);
    }

    private long pronti() {
        return amministrazione.getQueueInfo(CodaEventi.CODA).getMessageCount();
    }

    private long scartati() {
        return amministrazione.getQueueInfo(CodaEventi.SCARTATI).getMessageCount();
    }

    private static void attendi(BooleanSupplier condizione) {
        long fine = System.nanoTime() + ATTESA.toNanos();
        while (!condizione.getAsBoolean()) {
            assertThat(System.nanoTime()).as("condizione non raggiunta in %s", ATTESA).isLessThan(fine);
            LockSupport.parkNanos(Duration.ofMillis(100).toNanos());
        }
    }

    /** Orologio di PICUS nel contesto di questa prova. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Orologio {

        @Bean
        @Primary
        OrologioDiProva orologioDiProva() {
            return new OrologioDiProva(new AtomicReference<>(Duration.ZERO));
        }
    }

    /** Scorre con l'orologio di sistema e va solo avanti, di quanto il test lo {@linkplain #avanza avanza}. */
    static final class OrologioDiProva extends Clock {

        private final AtomicReference<Duration> anticipo;

        OrologioDiProva(AtomicReference<Duration> anticipo) {
            this.anticipo = anticipo;
        }

        void avanza(Duration durata) {
            anticipo.accumulateAndGet(durata, Duration::plus);
        }

        @Override
        public Instant instant() {
            return Instant.now().plus(anticipo.get());
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }
    }

    private static RabbitMQContainer avvia() {
        RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:4-management");
        broker.start();
        return broker;
    }
}
