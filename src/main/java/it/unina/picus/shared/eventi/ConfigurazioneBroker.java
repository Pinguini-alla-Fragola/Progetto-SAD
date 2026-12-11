package it.unina.picus.shared.eventi;

import java.net.URI;
import java.time.Clock;

import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory.ConfirmType;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

/**
 * Connessione al broker RabbitMQ, solo se {@code picus.broker.url} è impostato ({@link BrokerConfigurato}).
 *
 * <p>L'auto-configurazione di Spring Boot per RabbitMQ è esclusa in {@code PicusApplication}: si collegherebbe a
 * {@code localhost} anche senza broker e lo metterebbe nello stato di salute. Qui la connessione nasce solo quando
 * serve, con le conferme del broker per il relay, e lo stato di salute di PICUS non dipende dal broker: un broker
 * fermo ritarda gli eventi, che restano nell'outbox, ma non ferma l'applicazione.</p>
 *
 * <p>Ogni servizio dichiara gli exchange (l'operazione è idempotente): {@value #EXCHANGE} topic e {@value #DLX}
 * diretto, entrambi durevoli e senza argomenti. Le code le dichiara solo chi consuma, ciascuna con il proprio
 * dead-letter verso {@value #DLX}.</p>
 */
@Configuration(proxyBeanMethods = false)
@Conditional(BrokerConfigurato.class)
@EnableRabbit
class ConfigurazioneBroker {

    /** Exchange topic durevole di tutti gli eventi tra PICUS e i servizi. */
    static final String EXCHANGE = "picus.eventi";
    /** Exchange diretto dei messaggi morti: ogni coda vi manda i suoi con il proprio nome come chiave. */
    static final String DLX = "picus.eventi.dlx";
    /** Una consegna e 4 nuovi tentativi (1, 2, 4, 8 secondi) prima della coda dei messaggi morti. */
    private static final int NUOVI_TENTATIVI = 4;

    @Bean
    CachingConnectionFactory connessioneBroker(@Value("${" + BrokerConfigurato.PROPRIETA + "}") URI indirizzo) {
        CachingConnectionFactory connessione = new CachingConnectionFactory(indirizzo);
        connessione.setPublisherConfirmType(ConfirmType.SIMPLE);
        connessione.setConnectionNameStrategy(fabbrica -> "picus");
        return connessione;
    }

    @Bean
    RabbitTemplate rabbitTemplate(ConnectionFactory connessione) {
        return new RabbitTemplate(connessione);
    }

    @Bean
    AmqpAdmin amministrazioneBroker(ConnectionFactory connessione) {
        return new RabbitAdmin(connessione);
    }

    @Bean
    TopicExchange exchangeEventi() {
        return ExchangeBuilder.topicExchange(EXCHANGE).durable(true).build();
    }

    @Bean
    DirectExchange exchangeMessaggiMorti() {
        return ExchangeBuilder.directExchange(DLX).durable(true).build();
    }

    /**
     * Fabbrica dei consumatori ({@code @RabbitListener}) dei moduli: un messaggio che fallisce si riprova nello stesso
     * consumatore 4 volte (dopo 1, 2, 4 e 8 secondi), poi si rifiuta senza rimetterlo in coda, così RabbitMQ lo manda
     * alla coda dei messaggi morti di chi consuma.
     */
    @Bean
    SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(ConnectionFactory connessione) {
        SimpleRabbitListenerContainerFactory fabbrica = new SimpleRabbitListenerContainerFactory();
        fabbrica.setConnectionFactory(connessione);
        fabbrica.setPrefetchCount(10);
        fabbrica.setMissingQueuesFatal(false);
        fabbrica.setDefaultRequeueRejected(false);
        fabbrica.setAdviceChain(RetryInterceptorBuilder.stateless()
                .maxRetries(NUOVI_TENTATIVI)
                .backOffOptions(1_000, 2.0, 8_000)
                .recoverer(new RejectAndDontRequeueRecoverer())
                .build());
        return fabbrica;
    }

    @Bean(destroyMethod = "chiudi")
    RelayOutbox relayOutbox(JdbcClient jdbc, RabbitTemplate rabbit, TransactionTemplate transazioni, JsonMapper json,
                            Clock orologio) {
        return new RelayOutbox(jdbc, rabbit, transazioni, json, orologio);
    }
}
