package it.unina.picus.shared.eventi;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

/**
 * Vero se {@code picus.broker.url} ha un valore. La variabile vuota di {@code application.yml}
 * ({@code PICUS_BROKER_URL} non impostata) vale come assente: PICUS gira senza broker, come prima degli eventi.
 */
class BrokerConfigurato implements Condition {

    /** Proprietà con l'indirizzo AMQP del broker, per esempio {@code amqp://utente:password@rabbitmq:5672/picus}. */
    static final String PROPRIETA = "picus.broker.url";

    @Override
    public boolean matches(ConditionContext contesto, AnnotatedTypeMetadata metadati) {
        return StringUtils.hasText(contesto.getEnvironment().getProperty(PROPRIETA));
    }

    /** Il contrario: nessun broker configurato. */
    static class Assente implements Condition {

        @Override
        public boolean matches(ConditionContext contesto, AnnotatedTypeMetadata metadati) {
            return !StringUtils.hasText(contesto.getEnvironment().getProperty(PROPRIETA));
        }
    }
}
