package it.unina.picus.rendicontazioneremota.interno.integrazioni;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Binding.DestinationType;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import it.unina.picus.rendicontazioneremota.interno.applicazione.CodaEventi;
import it.unina.picus.rendicontazioneremota.interno.applicazione.ImpostazioniRendicontazione;

/**
 * Coda {@code picus.rendicontazione}, dichiarata da PICUS che la consuma: legata all'exchange topic
 * {@code picus.eventi} con la chiave {@code rendicontazione.#}; dopo 5 tentativi un messaggio passa all'exchange
 * diretto {@code picus.eventi.dlx} con il nome della coda come chiave, e da lì a {@code picus.rendicontazione.dlq}.
 * I due exchange li dichiara la configurazione del broker di PICUS. Senza broker restano definizioni inerti.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = ImpostazioniRendicontazione.PROPRIETA_INOLTRO_REMOTO, havingValue = "true")
class ConfigurazioneCodaRendicontazione {

    static final String EVENTI = "picus.eventi";
    static final String SCARTATI = "picus.eventi.dlx";
    static final String CHIAVE = "rendicontazione.#";

    @Bean
    Queue codaRendicontazione() {
        return QueueBuilder.durable(CodaEventi.CODA)
                .deadLetterExchange(SCARTATI)
                .deadLetterRoutingKey(CodaEventi.CODA)
                .build();
    }

    @Bean
    Queue codaRendicontazioneScartati() {
        return QueueBuilder.durable(CodaEventi.SCARTATI).build();
    }

    @Bean
    Binding legameRendicontazione() {
        return new Binding(CodaEventi.CODA, DestinationType.QUEUE, EVENTI, CHIAVE, null);
    }

    @Bean
    Binding legameRendicontazioneScartati() {
        return new Binding(CodaEventi.SCARTATI, DestinationType.QUEUE, SCARTATI, CodaEventi.CODA, null);
    }
}
