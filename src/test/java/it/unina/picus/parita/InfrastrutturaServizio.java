package it.unina.picus.parita;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.Callable;

import org.awaitility.Awaitility;
import org.awaitility.core.ConditionTimeoutException;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.Testcontainers;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Infrastruttura del servizio estratto per {@link ParitaServizioTest}, su una sola rete Docker: PostgreSQL 17 del
 * servizio (database {@code rendicontazione}), RabbitMQ 4 condiviso con PICUS e il container del servizio, con le
 * variabili di CONTRATTI §2.
 *
 * <p>Database, broker e chiavi partono prima del contesto Spring di PICUS, che ne riceve gli indirizzi. Il servizio
 * invece parte dopo, con {@link #avviaServizio(int, String)}: deve conoscere la porta di PICUS, nota solo a contesto avviato,
 * e alla prima lettura di {@code GET /interno/compilatori} deve trovare gli account dello scenario, che
 * {@code DatiSintetici} scrive direttamente nel database senza eventi. Per questo la porta del servizio sull'host è
 * scelta prima e legata al container all'avvio: PICUS legge {@code picus.rendicontazione.url} una sola volta.</p>
 */
final class InfrastrutturaServizio {

    /** Immagine del broker, la stessa del compose. */
    static final String IMMAGINE_BROKER = "rabbitmq:4-management";
    /** Porta del servizio nel container (CONTRATTI §2). */
    static final int PORTA_SERVIZIO = 8081;

    private static final String ALIAS_DATABASE = "postgres-rendicontazione";
    private static final String ALIAS_BROKER = "rabbitmq";
    private static final String NOME_DATABASE = "rendicontazione";
    private static final String UTENTE_DATABASE = "rendicontazione";
    private static final String PASSWORD_DATABASE = "rendicontazione-di-prova";

    private static InfrastrutturaServizio condivisa;

    private final Network rete = Network.newNetwork();
    private final PostgreSQLContainer database = new PostgreSQLContainer(PostgresqlDiProva.IMMAGINE)
            .withDatabaseName(NOME_DATABASE)
            .withUsername(UTENTE_DATABASE)
            .withPassword(PASSWORD_DATABASE)
            .withNetwork(rete)
            .withNetworkAliases(ALIAS_DATABASE);
    private final RabbitMQContainer broker = new RabbitMQContainer(DockerImageName.parse(IMMAGINE_BROKER))
            .withNetwork(rete)
            .withNetworkAliases(ALIAS_BROKER);
    private final KeyPair chiaviServizio = chiaviEd25519();
    private final int portaServizioSullHost = portaLibera();
    private GenericContainer<?> servizio;

    private InfrastrutturaServizio() {
    }

    /** {@return l'infrastruttura del processo, con database e broker avviati alla prima chiamata} */
    static synchronized InfrastrutturaServizio condivisa() {
        if (condivisa == null) {
            InfrastrutturaServizio nuova = new InfrastrutturaServizio();
            nuova.database.start();
            nuova.broker.start();
            condivisa = nuova;
        }
        return condivisa;
    }

    /** Ferma servizio, broker, database e rete, se sono partiti. */
    static synchronized void ferma() {
        if (condivisa != null) {
            if (condivisa.servizio != null) {
                condivisa.servizio.stop();
            }
            condivisa.broker.stop();
            condivisa.database.stop();
            condivisa.rete.close();
            condivisa = null;
        }
    }

    /** {@return {@code picus.rendicontazione.url}: il servizio sulla porta dell'host scelta in anticipo} */
    String indirizzoServizio() {
        return "http://localhost:" + portaServizioSullHost;
    }

    /** {@return {@code picus.broker.url}: il broker visto dall'host, con le credenziali} */
    String indirizzoBroker() {
        return "amqp://" + broker.getAdminUsername() + ":" + broker.getAdminPassword() + "@" + broker.getHost() + ":"
                + broker.getAmqpPort();
    }

    /** {@return {@code picus.interno.rendicontazione-chiave-pubblica}: PEM X.509 della chiave del servizio} */
    String chiavePubblicaPem() {
        return pem("PUBLIC KEY", chiaviServizio.getPublic().getEncoded());
    }

    /**
     * Avvia il servizio e aspetta la sua readiness (processo e database, CONTRATTI §2).
     *
     * @param portaPicus porta su cui risponde PICUS, raggiunta dal container come {@code host.testcontainers.internal}
     * @param immagine immagine Docker del servizio
     */
    void avviaServizio(int portaPicus, String immagine) {
        servizio = contenitoreServizio(portaPicus, immagine);
        servizio.start();
    }

    /**
     * Il container del servizio, configurato ma non avviato: rete, porta sull'host, variabili di CONTRATTI §2, log e
     * attesa della readiness.
     *
     * @param portaPicus porta su cui risponde PICUS, raggiunta dal container come {@code host.testcontainers.internal}
     * @param immagine immagine Docker del servizio
     * @return il container da avviare
     */
    GenericContainer<?> contenitoreServizio(int portaPicus, String immagine) {
        Testcontainers.exposeHostPorts(portaPicus);
        return new GenericContainer<>(DockerImageName.parse(immagine))
                .withNetwork(rete)
                .withNetworkAliases("picus-rendicontazione")
                .withExposedPorts(PORTA_SERVIZIO)
                .withEnv("RENDICONTAZIONE_DB_URL",
                        "jdbc:postgresql://" + ALIAS_DATABASE + ":5432/" + NOME_DATABASE)
                .withEnv("RENDICONTAZIONE_DB_USER", UTENTE_DATABASE)
                .withEnv("RENDICONTAZIONE_DB_PASSWORD", PASSWORD_DATABASE)
                .withEnv("RENDICONTAZIONE_BROKER_URL", "amqp://" + broker.getAdminUsername() + ":"
                        + broker.getAdminPassword() + "@" + ALIAS_BROKER + ":5672")
                .withEnv("RENDICONTAZIONE_PICUS_URL", "http://host.testcontainers.internal:" + portaPicus)
                .withEnv("RENDICONTAZIONE_CHIAVE", pem("PRIVATE KEY", chiaviServizio.getPrivate().getEncoded()))
                .withCreateContainerCmdModifier(comando -> comando.getHostConfig().withPortBindings(new PortBinding(
                        Ports.Binding.bindPort(portaServizioSullHost), new ExposedPort(PORTA_SERVIZIO))))
                .withLogConsumer(new Slf4jLogConsumer(LoggerFactory.getLogger("servizio-rendicontazione")))
                .waitingFor(Wait.forHttp("/actuator/health/readiness").forPort(PORTA_SERVIZIO).forStatusCode(200)
                        .withStartupTimeout(Duration.ofMinutes(3)));
    }

    /**
     * Aspetta che la replica del servizio contenga almeno {@code attesi} compilatori: la prima lettura di
     * {@code GET /interno/compilatori} è finita.
     *
     * @param attesi operatori e OPT dello scenario
     * @param massimo attesa massima
     * @throws AssertionError se la replica non si riempie in tempo
     */
    void attendiCompilatori(int attesi, Duration massimo) {
        attendi(massimo, () -> conta("select count(*) from compilatori") >= attesi,
                "Il servizio non ha letto i " + attesi + " compilatori da GET /interno/compilatori: controlla "
                        + "RENDICONTAZIONE_PICUS_URL, la chiave pubblica in picus.interno.rendicontazione-chiave-pubblica "
                        + "e il log «servizio-rendicontazione» in target/surefire-reports");
    }

    /**
     * Aspetta che la replica del servizio riporti lo stato di un account, arrivato con {@code AccountAggiornato}.
     *
     * @param account account dello scenario
     * @param stato stato atteso, per esempio {@code REVOCATO}
     * @param massimo attesa massima
     * @throws AssertionError se l'evento non arriva in tempo
     */
    void attendiStato(UUID account, String stato, Duration massimo) {
        attendi(massimo, () -> conta("select count(*) from compilatori where account_id = ? and stato = ?",
                        account, stato) == 1,
                "La replica del servizio non ha l'account " + account + " nello stato " + stato
                        + ": l'evento AccountAggiornato non è arrivato (outbox di PICUS, picus.broker.url, coda "
                        + "rendicontazione.utenze)");
    }

    private void attendi(Duration massimo, Callable<Boolean> condizione, String messaggio) {
        try {
            Awaitility.await().atMost(massimo).pollInterval(Duration.ofMillis(250))
                    .ignoreExceptionsInstanceOf(DataAccessException.class).until(condizione);
        } catch (ConditionTimeoutException scaduta) {
            throw new AssertionError(messaggio, scaduta);
        }
    }

    private int conta(String sql, Object... parametri) {
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(database.getJdbcUrl(),
                database.getUsername(), database.getPassword()));
        Integer quanti = jdbc.queryForObject(sql, Integer.class, parametri);
        return quanti == null ? 0 : quanti;
    }

    private static KeyPair chiaviEd25519() {
        try {
            return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        } catch (GeneralSecurityException errore) {
            throw new IllegalStateException("Ed25519 non disponibile nel JDK", errore);
        }
    }

    private static String pem(String tipo, byte[] der) {
        String corpo = Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der);
        return "-----BEGIN " + tipo + "-----\n" + corpo + "\n-----END " + tipo + "-----\n";
    }

    private static int portaLibera() {
        try (ServerSocket presa = new ServerSocket(0)) {
            return presa.getLocalPort();
        } catch (IOException errore) {
            throw new UncheckedIOException("Nessuna porta libera per il servizio", errore);
        }
    }
}
