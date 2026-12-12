package it.unina.picus.rendicontazione.compilatori;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import it.unina.picus.rendicontazione.ContenitoriDiProva;
import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;
import it.unina.picus.rendicontazione.comune.ServizioDiProva;

/**
 * Il consumatore ascolta davvero la coda {@code rendicontazione.utenze} su un RabbitMQ 4: un {@code AccountAggiornato}
 * pubblicato da Utenze sull'exchange {@code picus.eventi} arriva nella replica, una volta sola anche se ripubblicato.
 */
@IntegrazioneServizio
@TestPropertySource(properties = {ServizioDiProva.CONSUMATORI_ATTIVI + "=true",
    ConsumatoreEventiUtenze.ASCOLTO + "=true"})
@DisplayName("Eventi di Utenze ricevuti dal broker")
class ConsumatoreBrokerIntegrazioneTest {

    private static final RabbitMQContainer BROKER = new RabbitMQContainer(ContenitoriDiProva.RABBITMQ);

    @Autowired
    private RabbitTemplate rabbit;
    @Autowired
    private JdbcTemplate jdbc;

    private CompilatoriDiProva dati;

    @DynamicPropertySource
    static void broker(DynamicPropertyRegistry registro) {
        BROKER.start();
        registro.add("spring.rabbitmq.addresses", BROKER::getAmqpUrl);
    }

    @BeforeEach
    void prepara() {
        dati = new CompilatoriDiProva(jdbc);
        dati.svuota();
    }

    @AfterEach
    void ripristina() {
        dati.svuota();
    }

    @Test
    @DisplayName("Un AccountAggiornato pubblicato due volte con la stessa busta aggiorna la replica una volta")
    void accountAggiornatoDalBroker() {
        UUID account = UUID.randomUUID();
        UUID busta = UUID.randomUUID();
        Message messaggio = messaggio(busta, account, 9);

        rabbit.send("picus.eventi", "utenze.AccountAggiornato", messaggio);
        rabbit.send("picus.eventi", "utenze.AccountAggiornato", messaggio);

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(jdbc.queryForList(
                "select sequenza from compilatori where account_id = ?", Long.class, account)).containsExactly(9L));
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "select count(*) from messaggi_ricevuti where id = ?", Integer.class, busta)).isEqualTo(1));
    }

    private static Message messaggio(UUID busta, UUID account, long sequenza) {
        String corpo = """
                {"id":"%s","tipo":"AccountAggiornato","versioneSchema":1,"occorsoIl":"2026-12-12T01:00:00Z",
                "dati":{"accountId":"%s","ruolo":"OPT","stato":"ATTIVO","nome":"OPT dal broker",
                "riferimento":"S-BROKER","sequenza":%d}}""".formatted(busta, account, sequenza);
        MessageProperties proprieta = new MessageProperties();
        proprieta.setMessageId(busta.toString());
        proprieta.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        return new Message(corpo.getBytes(StandardCharsets.UTF_8), proprieta);
    }
}
