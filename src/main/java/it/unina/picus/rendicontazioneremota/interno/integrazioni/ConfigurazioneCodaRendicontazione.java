package it.unina.picus.rendicontazioneremota.interno.integrazioni;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import it.unina.picus.rendicontazioneremota.interno.applicazione.CodaEventi;
import it.unina.picus.rendicontazioneremota.interno.applicazione.ImpostazioniRendicontazione;

/**
 * Topologia della coda {@code picus.rendicontazione}, dichiarata da PICUS che la consuma: legata all'exchange topic
 * {@code picus.eventi} con la chiave {@code rendicontazione.#}; dopo 5 tentativi un messaggio passa all'exchange
 * diretto {@code picus.eventi.dlx} con il nome della coda come chiave, e da lì a {@code picus.rendicontazione.dlq}.
 * Le dichiarazioni sono idempotenti: le stesse di exchange e DLX le fa anche il servizio. Senza broker restano
 * definizioni inerti.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = ImpostazioniRendicontazione.REMOTA, havingValue = "true")
class ConfigurazioneCodaRendicontazione {

    static final String EVENTI = "picus.eventi";
    static final String SCARTATI = "picus.eventi.dlx";
    static final String CHIAVE = "rendicontazione.#";

    @Bean
    Declarables codaEventiRendicontazione() {
        TopicExchange eventi = new TopicExchange(EVENTI, true, false);
        DirectExchange scartati = new DirectExchange(SCARTATI, true, false);
        Queue coda = QueueBuilder.durable(CodaEventi.CODA)
                .deadLetterExchange(SCARTATI)
                .deadLetterRoutingKey(CodaEventi.CODA)
                .build();
        Queue codaScartati = QueueBuilder.durable(CodaEventi.SCARTATI).build();
        return new Declarables(eventi, scartati, coda, codaScartati,
                BindingBuilder.bind(coda).to(eventi).with(CHIAVE),
                BindingBuilder.bind(codaScartati).to(scartati).with(CodaEventi.CODA));
    }
}
