package it.unina.picus.shared.eventi;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Senza broker gli eventi restano nell'outbox: una volta al minuto un avviso nel log dice quanti aspettano, così chi
 * gestisce l'installazione sa che un servizio collegato non riceve gli aggiornamenti.
 */
@Component
@Conditional(BrokerConfigurato.Assente.class)
class AvvisoOutboxSenzaBroker {

    private static final Logger LOG = LoggerFactory.getLogger(AvvisoOutboxSenzaBroker.class);

    private final JdbcClient jdbc;

    AvvisoOutboxSenzaBroker(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
    void avvisa() {
        long inAttesa = inAttesa();
        if (inAttesa > 0) {
            LOG.warn("{} eventi aspettano nell'outbox: imposta PICUS_BROKER_URL per pubblicarli", inAttesa);
        }
    }

    long inAttesa() {
        return jdbc.sql("select count(*) from outbox_eventi where inviato_il is null").query(Long.class).single();
    }
}
