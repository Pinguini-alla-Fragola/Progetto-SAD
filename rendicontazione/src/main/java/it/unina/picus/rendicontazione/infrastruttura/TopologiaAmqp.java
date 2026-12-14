package it.unina.picus.rendicontazione.infrastruttura;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Exchange e code del servizio sul broker condiviso con PICUS. Ogni processo dichiara gli exchange (in modo
 * idempotente) e solo le proprie code: qui {@code rendicontazione.utenze}, che riceve gli eventi {@code utenze.*},
 * con la sua coda dei messaggi scartati. Gli argomenti devono restare identici a quelli dichiarati da PICUS per i suoi
 * oggetti, altrimenti il broker rifiuta la dichiarazione.
 */
@Configuration(proxyBeanMethods = false)
public class TopologiaAmqp {

    /** Exchange topic degli eventi tra PICUS e i servizi. */
    public static final String EVENTI = "picus.eventi";
    /** Exchange dei messaggi scartati dopo i tentativi. */
    public static final String SCARTATI = "picus.eventi.dlx";
    /** Coda degli eventi di utenze per la replica dei compilatori. */
    public static final String CODA_UTENZE = "rendicontazione.utenze";
    /** Prefisso delle chiavi di instradamento degli eventi pubblicati dal servizio. */
    public static final String PRODUTTORE = "rendicontazione";

    /**
     * Oggetti dichiarati all'apertura di ogni connessione al broker.
     *
     * @return exchange, code e collegamenti
     */
    @Bean
    public Declarables topologiaRendicontazione() {
        TopicExchange eventi = new TopicExchange(EVENTI, true, false);
        DirectExchange scartati = new DirectExchange(SCARTATI, true, false);
        Queue utenze = QueueBuilder.durable(CODA_UTENZE)
            .deadLetterExchange(SCARTATI)
            .deadLetterRoutingKey(CODA_UTENZE)
            .build();
        Queue utenzeScartati = QueueBuilder.durable(CODA_UTENZE + ".dlq").build();
        Binding daUtenze = BindingBuilder.bind(utenze).to(eventi).with("utenze.#");
        Binding scartatiUtenze = BindingBuilder.bind(utenzeScartati).to(scartati).with(CODA_UTENZE);
        return new Declarables(eventi, scartati, utenze, utenzeScartati, daUtenze, scartatiUtenze);
    }
}
