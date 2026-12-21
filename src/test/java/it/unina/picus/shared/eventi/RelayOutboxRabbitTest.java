package it.unina.picus.shared.eventi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Outbox e relay su RabbitMQ reale: un evento scritto in una transazione confermata arriva sull'exchange
 * {@code picus.eventi} nella busta concordata, con {@code message_id}, e viene segnato come inviato; un evento di una
 * transazione annullata non parte; con il broker fermo resta nell'outbox.
 */
@IntegrazionePostgresql
@DisplayName("Eventi: outbox e relay su RabbitMQ")
class RelayOutboxRabbitTest {

    private static final TipoEvento PROVA = new TipoEvento("utenze", "AccountAggiornato");
    private static RabbitMQContainer broker;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JdbcClient client;

    @Autowired
    private PlatformTransactionManager gestore;

    @Autowired
    private OutboxEventi outbox;

    @Autowired
    private JsonMapper json;

    @Autowired
    private Clock orologio;

    private DatiSintetici dati;
    private TransactionTemplate transazione;
    private CachingConnectionFactory connessione;
    private RabbitTemplate rabbit;
    private RelayOutbox relay;
    private Queue coda;
    private RabbitAdmin amministrazione;

    @BeforeAll
    static void avviaBroker() {
        broker = new RabbitMQContainer("rabbitmq:4-management");
        broker.start();
    }

    @AfterAll
    static void fermaBroker() {
        broker.stop();
    }

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        transazione = new TransactionTemplate(gestore);
        connessione = new CachingConnectionFactory(broker.getHost(), broker.getAmqpPort());
        connessione.setUsername(broker.getAdminUsername());
        connessione.setPassword(broker.getAdminPassword());
        connessione.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.SIMPLE);
        rabbit = new RabbitTemplate(connessione);
        amministrazione = new RabbitAdmin(connessione);
        TopicExchange exchange = new TopicExchange(ConfigurazioneBroker.EXCHANGE, true, false);
        amministrazione.declareExchange(exchange);
        coda = new Queue("prova-" + UUID.randomUUID(), true, false, false);
        amministrazione.declareQueue(coda);
        amministrazione.declareBinding(BindingBuilder.bind(coda).to(exchange).with("utenze.#"));
        relay = new RelayOutbox(client, rabbit, transazione, json, orologio);
    }

    @AfterEach
    void pulisci() {
        relay.chiudi();
        amministrazione.deleteQueue(coda.getName());
        connessione.destroy();
        dati.svuota();
    }

    @Test
    @DisplayName("Evento confermato: pubblicato nella busta, con message_id e content-type, poi segnato come inviato")
    void pubblica() {
        UUID account = UUID.randomUUID();
        EventoScritto scritto = transazione.execute(stato ->
                outbox.scrivi(PROVA, account.toString(), sequenza -> Map.of("accountId", account.toString(),
                        "sequenza", sequenza)));

        assertThat(relay.giro()).isFalse();

        Message messaggio = rabbit.receive(coda.getName(), Duration.ofSeconds(10).toMillis());
        assertThat(messaggio).isNotNull();
        assertThat(messaggio.getMessageProperties().getMessageId()).isEqualTo(scritto.id().toString());
        assertThat(messaggio.getMessageProperties().getContentType()).isEqualTo("application/json");
        assertThat(messaggio.getMessageProperties().getReceivedRoutingKey()).isEqualTo("utenze.AccountAggiornato");
        JsonNode busta = json.readTree(messaggio.getBody());
        assertThat(busta.get("id").asString()).isEqualTo(scritto.id().toString());
        assertThat(busta.get("tipo").asString()).isEqualTo("AccountAggiornato");
        assertThat(busta.get("versioneSchema").asInt()).isEqualTo(1);
        assertThat(busta.get("occorsoIl").asString()).isNotBlank();
        assertThat(busta.get("dati").get("sequenza").asLong()).isEqualTo(scritto.sequenza());
        assertThat(inviato(scritto.id())).isTrue();
    }

    @Test
    @DisplayName("Più eventi: arrivano in ordine di sequenza")
    void ordine() {
        for (int i = 0; i < 3; i++) {
            int numero = i;
            transazione.executeWithoutResult(stato -> outbox.scrivi(PROVA, "chiave", Map.of("numero", numero)));
        }

        relay.giro();

        for (int i = 0; i < 3; i++) {
            Message messaggio = rabbit.receive(coda.getName(), Duration.ofSeconds(10).toMillis());
            assertThat(json.readTree(messaggio.getBody()).get("dati").get("numero").asInt()).isEqualTo(i);
        }
    }

    @Test
    @DisplayName("Transazione annullata: nessuna riga nell'outbox, niente da pubblicare")
    void annullata() {
        assertThatThrownBy(() -> transazione.executeWithoutResult(stato -> {
            outbox.scrivi(PROVA, "chiave", Map.of("x", 1));
            throw new IllegalStateException("annullata");
        })).isInstanceOf(IllegalStateException.class);

        relay.giro();

        assertThat(jdbc.queryForObject("select count(*) from outbox_eventi", Long.class)).isZero();
        assertThat(rabbit.receive(coda.getName(), 500)).isNull();
    }

    @Test
    @DisplayName("Fuori da una transazione la scrittura è rifiutata")
    void soloInTransazione() {
        assertThatThrownBy(() -> outbox.scrivi(PROVA, "chiave", Map.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @DisplayName("Broker irraggiungibile: l'evento resta da inviare con un tentativo in più, il relay aspetta")
    void brokerFermo() {
        EventoScritto scritto = transazione.execute(stato -> outbox.scrivi(PROVA, "chiave", Map.of("x", 1)));
        CachingConnectionFactory spenta = new CachingConnectionFactory("localhost", 1);
        spenta.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.SIMPLE);
        RelayOutbox senzaBroker = new RelayOutbox(client, new RabbitTemplate(spenta), transazione, json, orologio);
        try {
            assertThat(senzaBroker.giro()).isFalse();

            assertThat(inviato(scritto.id())).isFalse();
            assertThat(tentativi(scritto.id())).isEqualTo(1);
            assertThat(senzaBroker.statoTentativi().fallimentiDiFila()).isEqualTo(1);
        } finally {
            senzaBroker.chiudi();
            spenta.destroy();
        }
    }

    @Test
    @DisplayName("Broker fermo e poi raggiungibile: il relay aspetta la scadenza, riprova e dopo la pubblicazione "
            + "azzera i tentativi")
    void ripresaDopoIlBrokerFermo() {
        EventoScritto scritto = transazione.execute(stato -> outbox.scrivi(PROVA, "chiave", Map.of("x", 1)));
        OrologioManuale manuale = new OrologioManuale(Instant.now(orologio));
        CachingConnectionFactory variabile = new CachingConnectionFactory("localhost", 1);
        variabile.setUsername(broker.getAdminUsername());
        variabile.setPassword(broker.getAdminPassword());
        variabile.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.SIMPLE);
        RelayOutbox conRipresa = new RelayOutbox(client, new RabbitTemplate(variabile), transazione, json, manuale);
        try {
            assertThat(conRipresa.giro()).isFalse();
            assertThat(conRipresa.statoTentativi()).isEqualTo(new StatoTentativi(1, manuale.instant().plusSeconds(1)));
            assertThat(tentativi(scritto.id())).isEqualTo(1);

            assertThat(conRipresa.giro()).isFalse();
            assertThat(conRipresa.statoTentativi().fallimentiDiFila()).isEqualTo(1);
            assertThat(tentativi(scritto.id())).as("in attesa il giro non riprova").isEqualTo(1);

            manuale.avanza(Duration.ofSeconds(1));
            assertThat(conRipresa.giro()).isFalse();
            assertThat(conRipresa.statoTentativi()).isEqualTo(new StatoTentativi(2, manuale.instant().plusSeconds(2)));
            assertThat(tentativi(scritto.id())).isEqualTo(2);

            variabile.setHost(broker.getHost());
            variabile.setPort(broker.getAmqpPort());
            variabile.resetConnection();
            manuale.avanza(Duration.ofSeconds(1));
            assertThat(conRipresa.giro()).isFalse();
            assertThat(inviato(scritto.id())).as("la seconda attesa è di due secondi").isFalse();

            manuale.avanza(Duration.ofSeconds(1));
            assertThat(conRipresa.giro()).isFalse();
            assertThat(conRipresa.statoTentativi()).isEqualTo(StatoTentativi.INIZIALE);
            assertThat(inviato(scritto.id())).isTrue();
            Message messaggio = rabbit.receive(coda.getName(), Duration.ofSeconds(10).toMillis());
            assertThat(messaggio).isNotNull();
            assertThat(messaggio.getMessageProperties().getMessageId()).isEqualTo(scritto.id().toString());
        } finally {
            conRipresa.chiudi();
            variabile.destroy();
        }
    }

    @Test
    @DisplayName("Pulizia: toglie gli eventi inviati da oltre il periodo di conservazione, mai l'ultimo di una chiave")
    void pulizia() {
        TipoEvento altro = new TipoEvento("utenze", "AltroEvento");
        EventoScritto vecchio = scrivi(PROVA, "a");
        EventoScritto recente = scrivi(PROVA, "a");
        EventoScritto ultimo = scrivi(PROVA, "a");
        EventoScritto unico = scrivi(PROVA, "b");
        EventoScritto altroTipo = scrivi(altro, "a");
        EventoScritto daInviare = scrivi(PROVA, "c");
        EventoScritto dopoDaInviare = scrivi(PROVA, "c");
        Instant scaduto = Instant.now(orologio).minus(RelayOutbox.CONSERVAZIONE).minusSeconds(60);
        for (EventoScritto evento : List.of(vecchio, ultimo, unico, altroTipo, dopoDaInviare)) {
            segnaInviato(evento, scaduto);
        }
        segnaInviato(recente, scaduto.plusSeconds(3600));
        var primaPerChiave = outbox.ultimeSequenze(PROVA, List.of("a", "b", "c"));
        long prima = outbox.ultimaSequenza();

        relay.pulisci();

        assertThat(jdbc.queryForList("select id from outbox_eventi", UUID.class)).containsExactlyInAnyOrder(
                recente.id(), ultimo.id(), unico.id(), altroTipo.id(), daInviare.id(), dopoDaInviare.id());
        assertThat(outbox.ultimeSequenze(PROVA, List.of("a", "b", "c")))
                .containsExactlyInAnyOrderElementsOf(primaPerChiave);
        assertThat(outbox.ultimaSequenza()).isEqualTo(prima);
    }

    private EventoScritto scrivi(TipoEvento tipo, String chiave) {
        return transazione.execute(stato -> outbox.scrivi(tipo, chiave, Map.of("x", 1)));
    }

    private void segnaInviato(EventoScritto evento, Instant quando) {
        jdbc.update("update outbox_eventi set inviato_il = ? where id = ?", quando.atOffset(ZoneOffset.UTC),
                evento.id());
    }

    private int tentativi(UUID id) {
        Integer tentativi = jdbc.queryForObject("select tentativi from outbox_eventi where id = ?", Integer.class, id);
        return tentativi == null ? 0 : tentativi;
    }

    private boolean inviato(UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select inviato_il is not null from outbox_eventi where id = ?",
                Boolean.class, id));
    }

    /** Orologio fermo che il test fa avanzare: le attese del relay passano senza aspettarle. */
    private static final class OrologioManuale extends Clock {

        private final AtomicReference<Instant> ora;

        OrologioManuale(Instant inizio) {
            this.ora = new AtomicReference<>(inizio);
        }

        void avanza(Duration durata) {
            ora.updateAndGet(adesso -> adesso.plus(durata));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }

        @Override
        public Instant instant() {
            return ora.get();
        }
    }
}
