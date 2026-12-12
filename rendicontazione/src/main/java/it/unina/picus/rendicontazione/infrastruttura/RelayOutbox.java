package it.unina.picus.rendicontazione.infrastruttura;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Pubblica sul broker gli eventi dell'outbox, nell'ordine in cui sono stati scritti. Ogni evento conta come inviato
 * solo dopo la conferma del broker e solo se almeno una coda lo ha ricevuto; altrimenti resta in outbox e il relay
 * riprova con attese crescenti fino a un minuto. Più istanze non pubblicano lo stesso evento insieme: le righe in
 * lavorazione sono bloccate con {@code for update skip locked}. Un evento può comunque arrivare due volte (conferma
 * persa): i consumatori lo riconoscono dall'id della busta.
 */
@Component
public class RelayOutbox {

    /** Versione dello schema della busta degli eventi. */
    public static final int VERSIONE_SCHEMA = 1;

    private static final Logger LOG = LoggerFactory.getLogger(RelayOutbox.class);
    private static final Duration PRIMA_ATTESA = Duration.ofSeconds(1);

    private final JdbcClient jdbc;
    private final RabbitTemplate broker;
    private final TransactionTemplate transazione;
    private final JsonMapper json;
    private final Clock orologio;
    private final ProprietaRendicontazione.Relay configurazione;

    private Duration attesa = Duration.ZERO;
    private Instant prossimoTentativo = Instant.EPOCH;

    /**
     * @param jdbc accesso al database del servizio
     * @param broker client del broker, con conferme e ritorni attivi
     * @param transazioni gestore delle transazioni
     * @param json serializzatore JSON dell'applicazione
     * @param orologio orologio, se l'applicazione ne definisce uno
     * @param proprieta configurazione del servizio
     */
    public RelayOutbox(JdbcClient jdbc, RabbitTemplate broker, PlatformTransactionManager transazioni,
                       JsonMapper json, ObjectProvider<Clock> orologio, ProprietaRendicontazione proprieta) {
        this.jdbc = jdbc;
        this.broker = broker;
        this.transazione = new TransactionTemplate(transazioni);
        this.json = json;
        this.orologio = orologio.getIfAvailable(Clock::systemUTC);
        this.configurazione = proprieta.relay();
    }

    /**
     * Giro periodico del relay: salta i giri finché non è passata l'attesa dopo un errore.
     */
    @Scheduled(fixedDelayString = "${rendicontazione.relay.intervallo:1s}")
    public synchronized void inoltraPeriodico() {
        if (orologio.instant().isBefore(prossimoTentativo)) {
            return;
        }
        inoltra();
    }

    /**
     * Pubblica un lotto di eventi in attesa e si ferma al primo errore, per non scavalcare l'ordine.
     *
     * @return eventi pubblicati in questo giro
     */
    public synchronized int inoltra() {
        AtomicInteger inviati = new AtomicInteger();
        transazione.executeWithoutResult(stato -> inviati.set(inoltraLotto()));
        return inviati.get();
    }

    /**
     * Ogni notte toglie gli eventi inviati più vecchi del periodo di conservazione.
     */
    @Scheduled(cron = "0 40 3 * * *", zone = "Europe/Rome")
    public void pulisci() {
        transazione.executeWithoutResult(stato -> jdbc.sql(
                "delete from outbox where inviato_il is not null and inviato_il < :limite")
            .param("limite", OffsetDateTime.ofInstant(
                orologio.instant().minus(configurazione.conservazione()), ZoneOffset.UTC))
            .update());
    }

    private int inoltraLotto() {
        List<EventoInAttesa> eventi = jdbc.sql("""
                select id, tipo, dati::text as dati, traceparent, creato_il
                from outbox
                where inviato_il is null
                order by creato_il, id
                limit :lotto
                for update skip locked""")
            .param("lotto", configurazione.lotto())
            .query((riga, numero) -> new EventoInAttesa(riga.getObject("id", UUID.class), riga.getString("tipo"),
                riga.getString("dati"), riga.getString("traceparent"),
                riga.getObject("creato_il", OffsetDateTime.class).toInstant()))
            .list();
        int inviati = 0;
        for (EventoInAttesa evento : eventi) {
            try {
                pubblica(evento);
            } catch (RuntimeException errore) {
                jdbc.sql("update outbox set tentativi = tentativi + 1 where id = :id").param("id", evento.id())
                    .update();
                rimanda(evento, errore);
                return inviati;
            }
            jdbc.sql("update outbox set inviato_il = :adesso, tentativi = tentativi + 1 where id = :id")
                .param("adesso", OffsetDateTime.ofInstant(orologio.instant(), ZoneOffset.UTC))
                .param("id", evento.id())
                .update();
            inviati++;
        }
        if (!attesa.isZero()) {
            LOG.info("Broker di nuovo raggiungibile: il relay dell'outbox riprende a pubblicare");
        }
        attesa = Duration.ZERO;
        prossimoTentativo = Instant.EPOCH;
        return inviati;
    }

    private void pubblica(EventoInAttesa evento) {
        ObjectNode busta = json.createObjectNode();
        busta.put("id", evento.id().toString());
        busta.put("tipo", evento.tipo());
        busta.put("versioneSchema", VERSIONE_SCHEMA);
        busta.put("occorsoIl", evento.creatoIl().toString());
        busta.set("dati", json.readTree(evento.dati()));

        MessageProperties proprieta = new MessageProperties();
        proprieta.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        proprieta.setContentEncoding("UTF-8");
        proprieta.setMessageId(evento.id().toString());
        proprieta.setType(evento.tipo());
        proprieta.setTimestamp(Date.from(evento.creatoIl()));
        proprieta.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        if (evento.traceparent() != null) {
            proprieta.setHeader("traceparent", evento.traceparent());
        }
        CorrelationData correlazione = new CorrelationData(evento.id().toString());
        broker.send(TopologiaAmqp.EVENTI, TopologiaAmqp.PRODUTTORE + "." + evento.tipo(),
            new Message(json.writeValueAsBytes(busta), proprieta), correlazione);
        CorrelationData.Confirm conferma = attendiConferma(correlazione);
        if (!conferma.ack()) {
            throw new AmqpException("Il broker ha rifiutato l'evento: " + conferma.reason());
        }
        if (correlazione.getReturned() != null) {
            throw new AmqpException("Nessuna coda collegata per l'evento " + evento.tipo());
        }
    }

    private CorrelationData.Confirm attendiConferma(CorrelationData correlazione) {
        try {
            return correlazione.getFuture().get(configurazione.attesaConferma().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AmqpException("Attesa della conferma interrotta", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new AmqpException("Conferma del broker non arrivata", e);
        }
    }

    private void rimanda(EventoInAttesa evento, RuntimeException errore) {
        Duration doppia = attesa.isZero() ? PRIMA_ATTESA : attesa.multipliedBy(2);
        attesa = doppia.compareTo(configurazione.attesaMassima()) > 0 ? configurazione.attesaMassima() : doppia;
        prossimoTentativo = orologio.instant().plus(attesa);
        LOG.warn("Evento {} {} non pubblicato, nuovo tentativo tra {} s: {}", evento.tipo(), evento.id(),
            attesa.toSeconds(), errore.getMessage());
    }

    private record EventoInAttesa(UUID id, String tipo, String dati, String traceparent, Instant creatoIl) {
    }
}
