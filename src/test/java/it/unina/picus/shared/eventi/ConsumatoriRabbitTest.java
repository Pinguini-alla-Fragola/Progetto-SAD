package it.unina.picus.shared.eventi;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageListener;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerEndpoint;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

/**
 * Fabbrica dei consumatori di PICUS: un messaggio che fallisce arriva al consumatore 5 volte in tutto (una consegna e
 * 4 nuovi tentativi), poi finisce nella coda dei messaggi morti di chi consuma, come da topologia concordata.
 */
@Tag("integrazione")
@DisplayName("Eventi: nuovi tentativi dei consumatori e coda dei messaggi morti")
class ConsumatoriRabbitTest {

    private static RabbitMQContainer broker;
    private static CachingConnectionFactory connessione;

    @BeforeAll
    static void avvia() {
        broker = new RabbitMQContainer("rabbitmq:4-management");
        broker.start();
        connessione = new CachingConnectionFactory(broker.getHost(), broker.getAmqpPort());
        connessione.setUsername(broker.getAdminUsername());
        connessione.setPassword(broker.getAdminPassword());
    }

    @AfterAll
    static void ferma() {
        connessione.destroy();
        broker.stop();
    }

    @Test
    @DisplayName("Cinque consegne, poi il messaggio è nella .dlq")
    void cinqueConsegnePoiDlq() throws Exception {
        RabbitAdmin amministrazione = new RabbitAdmin(connessione);
        ConfigurazioneBroker configurazione = new ConfigurazioneBroker();
        DirectExchange dlx = configurazione.exchangeMessaggiMorti();
        amministrazione.declareExchange(dlx);
        Queue coda = new Queue("prova.consumatore", true, false, false, Map.of(
                "x-dead-letter-exchange", ConfigurazioneBroker.DLX,
                "x-dead-letter-routing-key", "prova.consumatore"));
        Queue morti = new Queue("prova.consumatore.dlq", true);
        amministrazione.declareQueue(coda);
        amministrazione.declareQueue(morti);
        amministrazione.declareBinding(BindingBuilder.bind(morti).to(dlx).with("prova.consumatore"));

        AtomicInteger consegne = new AtomicInteger();
        SimpleRabbitListenerContainerFactory fabbrica = configurazione.rabbitListenerContainerFactory(connessione);
        SimpleRabbitListenerEndpoint consumatore = new SimpleRabbitListenerEndpoint();
        consumatore.setId("prova");
        consumatore.setQueueNames(coda.getName());
        consumatore.setMessageListener((MessageListener) messaggio -> {
            consegne.incrementAndGet();
            throw new IllegalStateException("consumatore guasto");
        });
        SimpleMessageListenerContainer contenitore = fabbrica.createListenerContainer(consumatore);
        contenitore.afterPropertiesSet();
        contenitore.start();
        try {
            RabbitTemplate rabbit = new RabbitTemplate(connessione);
            rabbit.send("", coda.getName(), new Message("{}".getBytes(StandardCharsets.UTF_8),
                    new MessageProperties()));

            Message morto = rabbit.receive(morti.getName(), Duration.ofSeconds(40).toMillis());

            assertThat(morto).isNotNull();
            assertThat(consegne.get()).isEqualTo(5);
        } finally {
            contenitore.stop();
            amministrazione.deleteQueue(coda.getName());
            amministrazione.deleteQueue(morti.getName());
        }
    }
}
