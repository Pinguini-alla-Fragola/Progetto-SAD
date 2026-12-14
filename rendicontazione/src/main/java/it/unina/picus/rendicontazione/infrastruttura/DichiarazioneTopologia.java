package it.unina.picus.rendicontazione.infrastruttura;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Dichiara exchange e code appena il broker risponde, senza aspettare la prima pubblicazione o il primo consumatore:
 * così gli eventi di utenze trovano la coda anche prima che il servizio ne abbia letto uno. Dopo il primo successo
 * è RabbitAdmin a ridichiarare tutto a ogni nuova connessione, per esempio dopo un riavvio del broker. Se il broker
 * non c'è il servizio parte lo stesso e ritenta più tardi.
 */
@Component
public class DichiarazioneTopologia {

    private static final Logger LOG = LoggerFactory.getLogger(DichiarazioneTopologia.class);

    private final AmqpAdmin amministrazione;
    private volatile boolean dichiarata;
    private volatile boolean avvisato;

    /**
     * @param amministrazione amministrazione del broker con gli oggetti di {@link TopologiaAmqp}
     */
    public DichiarazioneTopologia(AmqpAdmin amministrazione) {
        this.amministrazione = amministrazione;
    }

    /**
     * Prova a dichiarare la topologia finché non ci riesce, poi non fa più nulla.
     */
    @Scheduled(initialDelay = 0, fixedDelayString = "${rendicontazione.broker.nuovo-tentativo:30s}")
    public void dichiara() {
        if (dichiarata) {
            return;
        }
        try {
            amministrazione.initialize();
            dichiarata = true;
            LOG.info("Exchange e code dichiarati sul broker");
        } catch (AmqpException e) {
            if (avvisato) {
                LOG.debug("Broker ancora non raggiungibile: {}", e.getMessage());
            } else {
                avvisato = true;
                LOG.warn("Broker non raggiungibile, exchange e code saranno dichiarati appena risponde: {}",
                    e.getMessage());
            }
        }
    }

    /**
     * @return {@code true} dopo la prima dichiarazione riuscita
     */
    public boolean dichiarata() {
        return dichiarata;
    }
}
