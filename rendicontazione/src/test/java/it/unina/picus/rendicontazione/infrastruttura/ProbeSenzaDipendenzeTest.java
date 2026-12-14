package it.unina.picus.rendicontazione.infrastruttura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import it.unina.picus.rendicontazione.ContenitoriDiProva;

/**
 * Le dipendenze che decidono la readiness: senza broker il servizio è pronto e gli eventi aspettano nell'outbox;
 * senza database non è pronto, ma il processo resta vivo (liveness UP) e Docker non lo riavvia per questo.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DirtiesContext
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("Servizio di rendicontazione: readiness senza broker e senza database")
class ProbeSenzaDipendenzeTest {

    private static final PostgreSQLContainer DATABASE = new PostgreSQLContainer(ContenitoriDiProva.POSTGRES)
        .withDatabaseName("rendicontazione").withUsername("rendicontazione");
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    static {
        DATABASE.start();
    }

    @LocalServerPort
    private int porta;

    @Autowired
    private Outbox outbox;
    @Autowired
    private RelayOutbox relay;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private PlatformTransactionManager transazioni;

    @DynamicPropertySource
    static void dipendenze(DynamicPropertyRegistry registro) {
        registro.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registro.add("spring.datasource.username", DATABASE::getUsername);
        registro.add("spring.datasource.password", DATABASE::getPassword);
        // Nessun broker in ascolto su questa porta: è il caso di RabbitMQ fermo.
        registro.add("spring.rabbitmq.addresses", () -> "amqp://guest:guest@127.0.0.1:1/");
        registro.add("spring.rabbitmq.connection-timeout", () -> "1s");
        registro.add("rendicontazione.picus-url", () -> "http://127.0.0.1:1");
    }

    @AfterAll
    static void ferma() {
        DATABASE.stop();
    }

    @Test
    @Order(1)
    @DisplayName("broker fermo: readiness UP, l'evento resta in outbox con il tentativo contato")
    void senzaBroker() throws Exception {
        assertThat(stato("/actuator/health/readiness")).isEqualTo(200);
        assertThat(stato("/actuator/health/liveness")).isEqualTo(200);

        new TransactionTemplate(transazioni).executeWithoutResult(
            transazione -> outbox.scrivi("SchedaInviata", "scheda", Map.of("anno", 2026)));

        assertThat(relay.inoltra()).isZero();
        Map<String, Object> riga = jdbc.sql("select inviato_il, tentativi from outbox").query().singleRow();
        assertThat(riga.get("inviato_il")).isNull();
        assertThat(riga.get("tentativi")).isEqualTo(1);
    }

    @Test
    @Order(2)
    @DisplayName("database fermo: readiness 503, liveness ancora UP")
    void senzaDatabase() throws Exception {
        DATABASE.stop();

        await().atMost(Duration.ofSeconds(30)).untilAsserted(
            () -> assertThat(stato("/actuator/health/readiness")).isEqualTo(503));
        assertThat(stato("/actuator/health/liveness")).isEqualTo(200);
    }

    private int stato(String percorso) throws Exception {
        HttpRequest richiesta = HttpRequest.newBuilder(URI.create("http://localhost:" + porta + percorso))
            .timeout(Duration.ofSeconds(10)).GET().build();
        return CLIENT.send(richiesta, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
