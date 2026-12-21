package it.unina.picus.shared.eventi;

import java.nio.charset.StandardCharsets;
import java.sql.Types;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.LavoroSvegliabile;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Pubblica sul broker gli eventi dell'outbox non ancora inviati, in ordine di sequenza.
 *
 * <p>Ogni giro prenota un lotto con {@code for update skip locked} (più istanze non pubblicano la stessa riga
 * insieme), lo pubblica e aspetta la conferma del broker prima di segnare le righe come inviate: un evento confermato
 * non si perde, uno non confermato si ripubblica (consegna almeno una volta, il consumatore scarta i doppioni per
 * {@code message_id}). Se il broker non risponde il relay aspetta, raddoppiando l'attesa fino a un minuto.</p>
 */
class RelayOutbox implements SvegliaRelay {

    private static final Logger LOG = LoggerFactory.getLogger(RelayOutbox.class);

    /** Exchange topic durevole di tutti gli eventi tra PICUS e i servizi. */
    static final String EXCHANGE = "picus.eventi";
    /** Versione della busta e dello schema dei dati: tutti gli eventi di oggi sono alla prima. */
    static final int VERSIONE_SCHEMA = 1;
    /** Quanto resta un evento inviato, per ricostruire una consegna. */
    static final Duration CONSERVAZIONE = Duration.ofDays(30);
    private static final int LOTTO = 100;
    private static final long ATTESA_CONFERME_MS = 10_000;

    private final JdbcClient jdbc;
    private final RabbitTemplate rabbit;
    private final TransactionTemplate transazioni;
    private final JsonMapper json;
    private final Clock orologio;
    private final LavoroSvegliabile lavoro;

    private final AtomicReference<StatoTentativi> tentativi = new AtomicReference<>(StatoTentativi.INIZIALE);

    RelayOutbox(JdbcClient jdbc, RabbitTemplate rabbit, TransactionTemplate transazioni, JsonMapper json,
                Clock orologio) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
        this.transazioni = transazioni;
        this.json = json;
        this.orologio = orologio;
        this.lavoro = new LavoroSvegliabile("relay-outbox", this::giro);
    }

    @Override
    public void sveglia() {
        lavoro.sveglia();
    }

    /** Ripresa dopo un riavvio o un broker fermo: gli eventi scritti senza sveglia partono entro pochi secondi. */
    @Scheduled(fixedDelayString = "${picus.broker.controllo:PT5S}", initialDelayString = "PT5S")
    void controlloPeriodico() {
        lavoro.sveglia();
    }

    /**
     * Ogni notte toglie gli eventi inviati da più di {@link #CONSERVAZIONE}. L'ultimo di ogni tipo e chiave resta:
     * le fotografie ne leggono la sequenza ({@link OutboxEventi#ultimeSequenze}).
     */
    @Scheduled(cron = "0 45 3 * * *", zone = "Europe/Rome")
    void pulisci() {
        transazioni.executeWithoutResult(stato -> jdbc.sql("""
                delete from outbox_eventi o
                 where o.inviato_il < :limite
                   and exists (select 1 from outbox_eventi n
                                where n.tipo = o.tipo and n.chiave = o.chiave and n.sequenza > o.sequenza)
                """)
                .param("limite", Instant.now(orologio).minus(CONSERVAZIONE).atOffset(ZoneOffset.UTC),
                        Types.TIMESTAMP_WITH_TIMEZONE)
                .update());
    }

    void chiudi() {
        lavoro.chiudi();
    }

    /**
     * Un giro di pubblicazione. I giri del lavoro svegliabile non si sovrappongono; lo stato dei tentativi cambia
     * comunque con una sola sostituzione atomica, anche se il giro viene chiamato direttamente.
     *
     * @return vero se il lotto era pieno e possono esserci altre righe
     */
    boolean giro() {
        if (tentativi.get().inAttesa(Instant.now(orologio))) {
            return false;
        }
        try {
            Integer pubblicati = transazioni.execute(stato -> pubblicaLotto());
            StatoTentativi precedente = tentativi.getAndSet(StatoTentativi.INIZIALE);
            if (precedente.fallimentiDiFila() > 0) {
                LOG.info("Pubblicazione degli eventi ripresa dopo {} tentativi non riusciti",
                        precedente.fallimentiDiFila());
            }
            return pubblicati != null && pubblicati == LOTTO;
        } catch (RuntimeException e) {
            Instant fallito = Instant.now(orologio);
            StatoTentativi dopo = tentativi.updateAndGet(stato -> stato.dopoFallimento(fallito));
            contaTentativo();
            LOG.warn("Pubblicazione degli eventi non riuscita ({}), nuovo tentativo tra {} s",
                    e.getMessage(), dopo.attesa().toSeconds());
            return false;
        }
    }

    /** Lo stato dei tentativi in questo momento. */
    StatoTentativi statoTentativi() {
        return tentativi.get();
    }

    private int pubblicaLotto() {
        List<RigaOutbox> righe = jdbc.sql("""
                select id, tipo, sequenza, cast(dati as text) as dati, traceparent, creato_il
                  from outbox_eventi
                 where inviato_il is null
                 order by sequenza
                 fetch first :lotto rows only
                   for update skip locked
                """)
                .param("lotto", LOTTO)
                .query((riga, numero) -> new RigaOutbox(riga.getObject("id", UUID.class), riga.getString("tipo"),
                        riga.getLong("sequenza"), riga.getString("dati"), riga.getString("traceparent"),
                        riga.getObject("creato_il", OffsetDateTime.class).toInstant()))
                .list();
        if (righe.isEmpty()) {
            return 0;
        }
        rabbit.invoke(operazioni -> {
            for (RigaOutbox riga : righe) {
                operazioni.send(EXCHANGE, riga.tipo(), messaggio(riga));
            }
            operazioni.waitForConfirmsOrDie(ATTESA_CONFERME_MS);
            return null;
        });
        jdbc.sql("update outbox_eventi set inviato_il = :ora, tentativi = tentativi + 1 where id in (:ids)")
                .param("ora", Instant.now(orologio).atOffset(ZoneOffset.UTC), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("ids", righe.stream().map(RigaOutbox::id).toList())
                .update();
        return righe.size();
    }

    /** Il primo evento in attesa annota il tentativo non riuscito: si vede nella tabella da quanto è fermo. */
    private void contaTentativo() {
        try {
            transazioni.executeWithoutResult(stato -> jdbc.sql("""
                    update outbox_eventi set tentativi = tentativi + 1
                     where id = (select id from outbox_eventi where inviato_il is null order by sequenza
                                 fetch first 1 rows only for update skip locked)
                    """).update());
        } catch (RuntimeException e) {
            LOG.debug("Tentativo non annotato nell'outbox", e);
        }
    }

    private Message messaggio(RigaOutbox riga) {
        ObjectNode busta = json.createObjectNode();
        busta.put("id", riga.id().toString());
        busta.put("tipo", riga.nome());
        busta.put("versioneSchema", VERSIONE_SCHEMA);
        busta.put("occorsoIl", riga.creatoIl().toString());
        busta.set("dati", json.readTree(riga.dati()));
        MessageProperties proprieta = new MessageProperties();
        proprieta.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        proprieta.setContentEncoding(StandardCharsets.UTF_8.name());
        proprieta.setMessageId(riga.id().toString());
        proprieta.setType(riga.nome());
        proprieta.setAppId("picus");
        proprieta.setTimestamp(Date.from(riga.creatoIl()));
        proprieta.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        if (riga.traceparent() != null) {
            proprieta.setHeader("traceparent", riga.traceparent());
        }
        return new Message(json.writeValueAsBytes(busta), proprieta);
    }

    /**
     * Riga dell'outbox prenotata per la pubblicazione.
     *
     * @param id identificativo dell'evento
     * @param tipo chiave di instradamento, {@code <produttore>.<nome>}
     * @param sequenza sequenza dell'evento
     * @param dati dati JSON
     * @param traceparent contesto di traccia, se c'era
     * @param creatoIl istante della scrittura
     */
    record RigaOutbox(UUID id, String tipo, long sequenza, String dati, String traceparent, Instant creatoIl) {

        /** Il nome dell'evento, dopo il produttore. */
        String nome() {
            return tipo.substring(tipo.indexOf('.') + 1);
        }
    }
}
