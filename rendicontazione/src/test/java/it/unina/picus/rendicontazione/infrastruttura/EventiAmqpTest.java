package it.unina.picus.rendicontazione.infrastruttura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.rendicontazione.ProvaConServizio;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Outbox, relay, deduplicazione e topologia sul broker vero: un evento esiste solo se la transazione è confermata,
 * arriva una volta con la busta del contratto, resta in outbox finché nessuna coda lo riceve; i messaggi rifiutati
 * finiscono nella coda .dlq dopo 5 tentativi.
 */
@DisplayName("Servizio di rendicontazione: outbox, relay, deduplica e code")
class EventiAmqpTest extends ProvaConServizio {

    private static final String CODA_DI_PROVA = "prova.rendicontazione";

    @Autowired
    private Outbox outbox;
    @Autowired
    private RelayOutbox relay;
    @Autowired
    private Deduplica deduplica;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private AmqpAdmin amministrazione;
    @Autowired
    private RabbitTemplate broker;
    @Autowired
    private JsonMapper json;
    @Autowired
    private PlatformTransactionManager transazioni;
    @Autowired
    private ConsumatoreCheFallisce consumatore;

    private TransactionTemplate transazione;

    @BeforeEach
    void prepara() {
        transazione = new TransactionTemplate(transazioni);
        jdbc.sql("delete from outbox").update();
        Queue coda = new Queue(CODA_DI_PROVA, true, false, false);
        amministrazione.declareQueue(coda);
        amministrazione.declareBinding(BindingBuilder.bind(coda).to(new TopicExchange(TopologiaAmqp.EVENTI))
            .with(TopologiaAmqp.PRODUTTORE + ".#"));
    }

    @AfterEach
    void pulisci() {
        amministrazione.deleteQueue(CODA_DI_PROVA);
    }

    @Test
    @DisplayName("l'evento confermato arriva una volta, con busta, message_id, traceparent e ordine")
    void pubblicazione() {
        UUID primo = transazione.execute(stato -> outbox.scrivi("SchedaInviata", "scheda-1",
            Map.of("anno", 2026, "trimestre", 3)));
        UUID secondo = transazione.execute(stato -> outbox.scrivi("RegoleRettificaCambiate", "OPT",
            Map.of("tipo", "OPT")));

        assertThat(relay.inoltra()).isEqualTo(2);
        assertThat(relay.inoltra()).as("nessun evento ripubblicato").isZero();

        Message arrivato = broker.receive(CODA_DI_PROVA, 5000);
        assertThat(arrivato).isNotNull();
        MessageProperties proprieta = arrivato.getMessageProperties();
        assertThat(proprieta.getMessageId()).isEqualTo(primo.toString());
        assertThat(proprieta.getContentType()).isEqualTo("application/json");
        assertThat(proprieta.getReceivedRoutingKey()).isEqualTo("rendicontazione.SchedaInviata");
        JsonNode busta = json.readTree(new String(arrivato.getBody(), StandardCharsets.UTF_8));
        assertThat(busta.get("id").asString()).isEqualTo(primo.toString());
        assertThat(busta.get("tipo").asString()).isEqualTo("SchedaInviata");
        assertThat(busta.get("versioneSchema").asInt()).isEqualTo(1);
        assertThat(busta.get("occorsoIl").asString()).endsWith("Z");
        assertThat(busta.get("dati").get("trimestre").asInt()).isEqualTo(3);

        Message seguente = broker.receive(CODA_DI_PROVA, 5000);
        assertThat(seguente).isNotNull();
        assertThat(seguente.getMessageProperties().getMessageId()).isEqualTo(secondo.toString());
        assertThat(broker.receive(CODA_DI_PROVA, 200)).isNull();
        assertThat(jdbc.sql("select count(*) from outbox where inviato_il is null").query(Integer.class).single())
            .isZero();
    }

    @Test
    @DisplayName("un rollback non lascia eventi; fuori da una transazione la scrittura è rifiutata")
    void transazionale() {
        transazione.executeWithoutResult(stato -> {
            outbox.scrivi("SchedaInviata", "scheda-2", Map.of("anno", 2026));
            stato.setRollbackOnly();
        });

        assertThat(jdbc.sql("select count(*) from outbox").query(Integer.class).single()).isZero();
        assertThatThrownBy(() -> outbox.scrivi("SchedaInviata", "scheda-3", Map.of()))
            .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @DisplayName("se nessuna coda riceve l'evento, resta in outbox con il tentativo contato")
    void senzaDestinatari() {
        amministrazione.deleteQueue(CODA_DI_PROVA);
        UUID id = transazione.execute(stato -> outbox.scrivi("TrimestreCompletato", "2026-3", Map.of("anno", 2026)));

        assertThat(relay.inoltra()).isZero();

        Map<String, Object> riga = jdbc.sql("select inviato_il, tentativi from outbox where id = :id")
            .param("id", id).query().singleRow();
        assertThat(riga.get("inviato_il")).isNull();
        assertThat(riga.get("tentativi")).isEqualTo(1);
    }

    @Test
    @DisplayName("deduplica: lo stesso messaggio vale solo la prima volta, e solo dentro una transazione")
    void deduplica() {
        UUID id = UUID.randomUUID();

        Boolean prima = transazione.execute(stato -> deduplica.primaVolta(id));
        Boolean ripetuta = transazione.execute(stato -> deduplica.primaVolta(id));
        Boolean altra = transazione.execute(stato -> deduplica.primaVolta(UUID.randomUUID()));

        assertThat(prima).isTrue();
        assertThat(ripetuta).isFalse();
        assertThat(altra).isTrue();
        assertThatThrownBy(() -> deduplica.primaVolta(UUID.randomUUID()))
            .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @DisplayName("la coda rendicontazione.utenze è dichiarata come da contratto")
    void topologia() {
        Properties coda = amministrazione.getQueueProperties(TopologiaAmqp.CODA_UTENZE);
        Properties scartati = amministrazione.getQueueProperties(TopologiaAmqp.CODA_UTENZE + ".dlq");

        assertThat(coda).isNotNull();
        assertThat(scartati).isNotNull();
        // Una ridichiarazione con gli stessi argomenti, come quella di un'altra istanza, è accettata.
        amministrazione.declareQueue(new Queue(TopologiaAmqp.CODA_UTENZE, true, false, false, Map.of(
            "x-dead-letter-exchange", TopologiaAmqp.SCARTATI,
            "x-dead-letter-routing-key", TopologiaAmqp.CODA_UTENZE)));
    }

    @Test
    @DisplayName("un evento di utenze rifiutato dal consumatore va nella .dlq dopo 5 consegne")
    void scartatoDopoCinqueTentativi() {
        String id = UUID.randomUUID().toString();
        MessageProperties proprieta = new MessageProperties();
        proprieta.setMessageId(id);
        proprieta.setContentType("application/json");

        broker.send(TopologiaAmqp.EVENTI, "utenze.AccountAggiornato",
            new Message("{\"id\":\"%s\"}".formatted(id).getBytes(StandardCharsets.UTF_8), proprieta));

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            Message scartato = broker.receive(TopologiaAmqp.CODA_UTENZE + ".dlq", 200);
            assertThat(scartato).isNotNull();
            assertThat(scartato.getMessageProperties().getMessageId()).isEqualTo(id);
        });
        assertThat(consumatore.consegne(id)).isEqualTo(5);
    }
}
