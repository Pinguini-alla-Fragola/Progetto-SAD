package it.unina.picus.shared;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * L'unico PostgreSQL 17 di prova di ogni processo di test.
 *
 * <p>Il container parte alla prima richiesta e resta acceso fino alla fine della JVM, quando lo ferma Ryuk. Nessun
 * test e nessun contesto Spring lo avvia o lo ferma: tutti chiedono qui un database proprio, creato nello stesso
 * container. Così ogni contesto Spring e ogni test di migrazione restano isolati come quando avevano un container
 * ciascuno, ma si paga un solo avvio di Docker per processo.</p>
 *
 * <p>Per i contesti con la configurazione standard il database nasce come copia ({@code create database … template})
 * di un modello già migrato una volta sola; Flyway nel contesto trova lo schema aggiornato e si limita a validarlo.
 * Lo stesso vale per i test di migrazione: {@link #databaseAllaVersione(String)} migra un modello per ogni versione
 * di partenza e ne dà una copia nuova a ogni test.</p>
 */
public final class PostgresqlCondiviso {

    /** Immagine allineata a {@code docker-compose.yml}. */
    public static final String IMMAGINE = "postgres:17";

    /** Le stesse location di {@code spring.flyway.locations} in {@code application.yml}, risolte per PostgreSQL. */
    public static final String[] LOCATION_FLYWAY = {"classpath:db/migration", "classpath:db/postgresql"};

    /** Connessioni ammesse dal container: abbondano per i pool di tutti i contesti di un processo. */
    private static final int CONNESSIONI_MASSIME = 500;

    private static final String ULTIMA = "ultima";

    private static final AtomicInteger CONTATORE = new AtomicInteger();
    private static final Map<String, String> MODELLI = new ConcurrentHashMap<>();

    private static volatile PostgreSQLContainer container;

    private PostgresqlCondiviso() {
    }

    /** Il container condiviso, avviato alla prima chiamata. */
    public static PostgreSQLContainer container() {
        PostgreSQLContainer attuale = container;
        if (attuale == null) {
            synchronized (PostgresqlCondiviso.class) {
                attuale = container;
                if (attuale == null) {
                    if (!DockerClientFactory.instance().isDockerAvailable()) {
                        throw new IllegalStateException(
                                "I test di integrazione richiedono Docker: avvia Docker e rilancia la build.");
                    }
                    // Ogni contesto Spring tenuto in cache dal processo conserva il suo pool di connessioni:
                    // con le 100 connessioni predefinite di PostgreSQL gli ultimi contesti non partirebbero.
                    attuale = new PostgreSQLContainer(IMMAGINE)
                            .withCommand("postgres", "-c", "fsync=off", "-c", "max_connections=" + CONNESSIONI_MASSIME);
                    attuale.start();
                    container = attuale;
                }
            }
        }
        return attuale;
    }

    /** Un database vuoto, senza schema, con un nome mai usato prima. */
    public static Database databaseVuoto(String prefisso) {
        String nome = nomeNuovo(prefisso);
        esegui("create database " + nome);
        return new Database(nome);
    }

    /** Un database nuovo con tutte le migrazioni applicate, copiato dal modello. */
    public static Database databaseMigrato(String prefisso) {
        return copia(modello(ULTIMA), prefisso);
    }

    /**
     * Un database nuovo portato con Flyway fino a {@code versione} compresa, copiato da un modello migrato una sola
     * volta per versione. È il punto di partenza dei test che verificano la migrazione successiva.
     */
    public static Database databaseAllaVersione(String versione) {
        return copia(modello(versione), "v" + versione.replace('.', '_'));
    }

    /** Configurazione Flyway con le location dell'applicazione e la versione obiettivo, {@code null} per l'ultima. */
    public static FluentConfiguration flyway(String url, String versioneObiettivo) {
        FluentConfiguration configurazione = Flyway.configure()
                .dataSource(url, container().getUsername(), container().getPassword())
                .locations(LOCATION_FLYWAY);
        return versioneObiettivo == null ? configurazione : configurazione.target(versioneObiettivo);
    }

    private static String modello(String versione) {
        return MODELLI.computeIfAbsent(versione, chiave -> {
            Database modello = databaseVuoto("modello_" + chiave.replace('.', '_'));
            flyway(modello.url(), ULTIMA.equals(chiave) ? null : chiave).load().migrate();
            return modello.nome();
        });
    }

    private static Database copia(String modello, String prefisso) {
        String nome = nomeNuovo(prefisso);
        // Il modello non ha connessioni aperte: Flyway e le copie precedenti usano connessioni proprie già chiuse.
        esegui("create database " + nome + " template " + modello);
        return new Database(nome);
    }

    private static String nomeNuovo(String prefisso) {
        String pulito = prefisso.toLowerCase().replaceAll("[^a-z0-9_]", "_");
        String suffisso = CONTATORE.incrementAndGet() + "_" + UUID.randomUUID().toString().substring(0, 8);
        return (pulito + "_" + suffisso).substring(0, Math.min(63, pulito.length() + 1 + suffisso.length()));
    }

    private static void esegui(String sql) {
        PostgreSQLContainer postgres = container();
        try (Connection connessione = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                Statement istruzione = connessione.createStatement()) {
            istruzione.execute(sql);
        } catch (SQLException errore) {
            throw new IllegalStateException("Comando non riuscito sul PostgreSQL di prova: " + sql, errore);
        }
    }

    /** Un database del container condiviso, con le credenziali del container. */
    public record Database(String nome) {

        public String url() {
            PostgreSQLContainer postgres = container();
            return "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/" + nome;
        }

        public String utente() {
            return container().getUsername();
        }

        public String password() {
            return container().getPassword();
        }

        public DriverManagerDataSource sorgente() {
            return new DriverManagerDataSource(url(), utente(), password());
        }

        public JdbcTemplate jdbc() {
            return new JdbcTemplate(sorgente());
        }

        /** Flyway su questo database, fino a {@code versioneObiettivo} o all'ultima se è {@code null}. */
        public Flyway flyway(String versioneObiettivo) {
            return PostgresqlCondiviso.flyway(url(), versioneObiettivo).load();
        }
    }
}
