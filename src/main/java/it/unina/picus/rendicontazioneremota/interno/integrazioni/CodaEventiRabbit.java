package it.unina.picus.rendicontazioneremota.interno.integrazioni;

import java.util.Optional;

import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import it.unina.picus.rendicontazioneremota.interno.applicazione.CodaEventi;
import it.unina.picus.rendicontazioneremota.interno.applicazione.ImpostazioniRendicontazione;

/** Conta i messaggi delle code con una dichiarazione passiva sul broker: nessuna coda viene creata qui. */
@Component
@ConditionalOnProperty(name = ImpostazioniRendicontazione.PROPRIETA_INOLTRO_REMOTO, havingValue = "true")
class CodaEventiRabbit implements CodaEventi {

    private final ObjectProvider<AmqpAdmin> broker;

    CodaEventiRabbit(ObjectProvider<AmqpAdmin> broker) {
        this.broker = broker;
    }

    @Override
    public Optional<Conteggi> conteggi() {
        AmqpAdmin admin = broker.getIfAvailable();
        if (admin == null) {
            return Optional.empty();
        }
        try {
            QueueInformation coda = admin.getQueueInfo(CODA);
            QueueInformation scartati = admin.getQueueInfo(SCARTATI);
            if (coda == null || scartati == null) {
                return Optional.empty();
            }
            return Optional.of(new Conteggi(coda.getMessageCount(), scartati.getMessageCount()));
        } catch (AmqpException e) {
            return Optional.empty();
        }
    }
}
