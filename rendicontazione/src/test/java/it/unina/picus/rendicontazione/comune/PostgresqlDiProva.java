package it.unina.picus.rendicontazione.comune;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

import it.unina.picus.rendicontazione.ContenitoriDiProva;

/**
 * L'unico PostgreSQL di prova del processo di test: parte alla prima richiesta e lo ferma Ryuk alla fine della JVM.
 * Ogni contesto Spring e ogni test di migrazione chiede qui un database proprio nello stesso container.
 */
public final class PostgresqlDiProva {


    private static final AtomicInteger CONTATORE = new AtomicInteger();
    private static volatile PostgreSQLContainer container;

    private PostgresqlDiProva() {
    }

    /** {@return il container condiviso, avviato alla prima chiamata} */
    public static PostgreSQLContainer container() {
        PostgreSQLContainer attuale = container;
        if (attuale == null) {
            synchronized (PostgresqlDiProva.class) {
                attuale = container;
                if (attuale == null) {
                    if (!DockerClientFactory.instance().isDockerAvailable()) {
                        throw new IllegalStateException(
                                "I test di integrazione richiedono Docker: avvia Docker e rilancia la build.");
                    }
                    attuale = new PostgreSQLContainer(ContenitoriDiProva.POSTGRES)
                            .withCommand("postgres", "-c", "fsync=off", "-c", "max_connections=300");
                    attuale.start();
                    container = attuale;
                }
            }
        }
        return attuale;
    }

    /**
     * @param prefisso prefisso del nome, per riconoscerlo nei log
     * @return un database vuoto, senza schema, con un nome mai usato prima
     */
    public static Database databaseVuoto(String prefisso) {
        String nome = (prefisso + "_" + CONTATORE.incrementAndGet() + "_"
                + UUID.randomUUID().toString().substring(0, 8)).toLowerCase().replaceAll("[^a-z0-9_]", "_");
        PostgreSQLContainer postgres = container();
        try (Connection connessione = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(),
                postgres.getPassword()); Statement istruzione = connessione.createStatement()) {
            istruzione.execute("create database " + nome);
        } catch (SQLException errore) {
            throw new IllegalStateException("Database di prova non creato: " + nome, errore);
        }
        return new Database(nome);
    }

    /**
     * Un database del container condiviso, con le credenziali del container.
     *
     * @param nome nome del database
     */
    public record Database(String nome) {

        /** {@return l'URL JDBC del database} */
        public String url() {
            PostgreSQLContainer postgres = container();
            return "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/" + nome;
        }

        /** {@return l'utente del container} */
        public String utente() {
            return container().getUsername();
        }

        /** {@return la password del container} */
        public String password() {
            return container().getPassword();
        }

        /** {@return un JdbcTemplate senza pool sul database} */
        public JdbcTemplate jdbc() {
            return new JdbcTemplate(new DriverManagerDataSource(url(), utente(), password()));
        }

        /**
         * @param versioneObiettivo ultima versione da applicare, {@code null} per tutte
         * @return Flyway con le migrazioni del servizio su questo database
         */
        public Flyway flyway(String versioneObiettivo) {
            var configurazione = Flyway.configure().dataSource(url(), utente(), password())
                    .locations("classpath:db/migration");
            return (versioneObiettivo == null ? configurazione : configurazione.target(versioneObiettivo)).load();
        }
    }
}
