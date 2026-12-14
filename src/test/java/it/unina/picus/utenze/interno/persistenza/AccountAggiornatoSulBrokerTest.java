package it.unina.picus.utenze.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Dall'inizio alla fine, con l'applicazione configurata con {@code picus.broker.url}: la revoca di un operatore dal
 * Banco arriva sul broker come {@code utenze.AccountAggiornato}, senza chiamare il relay a mano, e l'outbox la segna
 * come inviata.
 */
@IntegrazionePostgresql
@DisplayName("Utenze: AccountAggiornato dalla revoca fino a RabbitMQ")
class AccountAggiornatoSulBrokerTest {

    private static final RabbitMQContainer BROKER = avvia();

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AmministrazioneUtenze amministrazione;

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private AmqpAdmin amministrazioneBroker;

    @Autowired
    private JsonMapper json;

    private DatiSintetici dati;
    private Queue coda;

    @DynamicPropertySource
    static void broker(DynamicPropertyRegistry proprieta) {
        proprieta.add("picus.broker.url", () -> "amqp://" + BROKER.getAdminUsername() + ":"
                + BROKER.getAdminPassword() + "@" + BROKER.getHost() + ":" + BROKER.getAmqpPort());
        proprieta.add("picus.broker.controllo", () -> "PT1S");
    }

    @AfterAll
    static void ferma() {
        BROKER.stop();
    }

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        coda = new Queue("prova.utenze." + UUID.randomUUID(), true, false, false);
        amministrazioneBroker.declareQueue(coda);
        amministrazioneBroker.declareBinding(BindingBuilder.bind(coda)
                .to(new TopicExchange("picus.eventi")).with("utenze.#"));
    }

    @AfterEach
    void pulisci() {
        amministrazioneBroker.deleteQueue(coda.getName());
        dati.svuota();
    }

    @Test
    @DisplayName("Revoca di un operatore: la fotografia REVOCATO arriva sul broker e l'outbox la segna inviata")
    void revocaSulBroker() {
        UUID operatore = dati.operatore("Giulia Russo", "INTERNO_BANCO", "napoli", false);

        amministrazione.revocaUtenzaOperatore(
                new IdentitaAutenticata(dati.banco("Banco di prova"), RuoloUtente.BANCO), operatore);

        Message messaggio = rabbit.receive(coda.getName(), Duration.ofSeconds(20).toMillis());
        assertThat(messaggio).isNotNull();
        assertThat(messaggio.getMessageProperties().getReceivedRoutingKey()).isEqualTo("utenze.AccountAggiornato");
        JsonNode busta = json.readTree(messaggio.getBody());
        assertThat(busta.get("tipo").asString()).isEqualTo("AccountAggiornato");
        assertThat(busta.get("dati").get("accountId").asString()).isEqualTo(operatore.toString());
        assertThat(busta.get("dati").get("stato").asString()).isEqualTo("REVOCATO");
        assertThat(messaggio.getMessageProperties().getMessageId()).isEqualTo(busta.get("id").asString());
        // Il relay segna l'evento come inviato dopo la conferma del broker: il messaggio può arrivare alla coda
        // prima di quell'aggiornamento.
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(
                jdbc.queryForObject("select count(*) from outbox_eventi where inviato_il is null", Long.class))
                .isZero());
    }

    private static RabbitMQContainer avvia() {
        RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:4-management");
        broker.start();
        return broker;
    }
}
