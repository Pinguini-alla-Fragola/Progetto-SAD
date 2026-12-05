package it.unina.picus.richieste.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.PostgresqlDiProva;

/**
 * V37 (BUG-003, BUG-004): ammette l'esito RITIRATO e gli avvisi CONTATTO_RITIRATO e RISPOSTA_TARDIVA e
 * ritira i contatti rimasti in attesa su pratiche già uscite dalla ricerca, senza toccare quelli delle
 * pratiche Prese in carico.
 */
@Testcontainers
@DisplayName("Migrazione V37 del ritiro dei contatti su database PostgreSQL esistente")
class MigrazioneRitiroContattiTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresqlDiProva.IMMAGINE);

    private static final Instant INVIO = Instant.parse("2026-10-01T09:00:00Z");

    @Test
    @DisplayName("da V36 i contatti in attesa delle pratiche chiuse diventano ritirati, gli altri restano")
    void contattiInAttesaDellePraticheChiuse() {
        String url = databaseVuoto();
        JdbcTemplate jdbc = new JdbcTemplate(sorgente(url));
        flyway(url, "36").migrate();
        var dati = new DatiSintetici(jdbc);
        UUID titolare = dati.opt("OPT titolare", "napoli");
        UUID erogatore = dati.opt("OPT erogatrice", "napoli");
        long misura = dati.misura("M01");
        UUID annullata = dati.richiesta(titolare, misura, "napoli", "ANNULLATA", INVIO);
        UUID rifiutata = dati.richiesta(titolare, misura, "napoli", "RIFIUTATA", INVIO);
        UUID inRicerca = dati.richiesta(titolare, misura, "napoli", "PRESA_IN_CARICO", INVIO);
        UUID apertoSuAnnullata = contatto(jdbc, annullata, erogatore, "IN_ATTESA");
        UUID apertoSuRifiutata = contatto(jdbc, rifiutata, erogatore, "IN_ATTESA");
        UUID rispostoSuAnnullata = contatto(jdbc, annullata, erogatore, "NON_DISPONIBILE");
        UUID apertoInRicerca = contatto(jdbc, inRicerca, erogatore, "IN_ATTESA");

        assertThat(flyway(url, null).migrate().success).isTrue();

        assertThat(dati.esitoContatto(apertoSuAnnullata)).isEqualTo("RITIRATO");
        assertThat(dati.esitoContatto(apertoSuRifiutata)).isEqualTo("RITIRATO");
        assertThat(dati.esitoContatto(rispostoSuAnnullata)).isEqualTo("NON_DISPONIBILE");
        assertThat(dati.esitoContatto(apertoInRicerca)).isEqualTo("IN_ATTESA");
        assertThat(jdbc.queryForObject("select count(*) from comunicazioni_avvisi_operativi", Integer.class))
                .as("nessun avviso a posteriori").isZero();
    }

    @Test
    @DisplayName("gli avvisi di ritiro e di risposta tardiva sono legati al contatto come quello di disponibilità")
    void avvisoDiRitiroLegatoAlContatto() {
        String url = databaseVuoto();
        JdbcTemplate jdbc = new JdbcTemplate(sorgente(url));
        flyway(url, null).migrate();
        var dati = new DatiSintetici(jdbc);
        UUID titolare = dati.opt("OPT titolare", "napoli");
        UUID erogatore = dati.opt("OPT erogatrice", "napoli");
        UUID richiesta = dati.richiesta(titolare, dati.misura("M01"), "napoli", "PRESA_IN_CARICO", INVIO);
        UUID contatto = contatto(jdbc, richiesta, erogatore, "RITIRATO");

        avviso(jdbc, richiesta, contatto, erogatore, "CONTATTO_RITIRATO");
        avviso(jdbc, richiesta, contatto, erogatore, "RISPOSTA_TARDIVA");

        assertThatThrownBy(() -> avviso(jdbc, richiesta, null, erogatore, "CONTATTO_RITIRATO"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> avviso(jdbc, richiesta, contatto, titolare, "CONTATTO_RITIRATO"))
                .as("solo al destinatario del contatto").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> avviso(jdbc, richiesta, null, erogatore, "RISPOSTA_TARDIVA"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static UUID contatto(JdbcTemplate jdbc, UUID richiesta, UUID erogatore, String esito) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into richieste_contatti_disponibilita
                    (id, richiesta_id, erogatore_id, ambito, nome_misura, inviato_il, esito)
                values (?, ?, ?, 'STESSO_COMUNE', 'Misura sintetica', ?, ?)
                """, id, richiesta, erogatore, Timestamp.from(INVIO), esito);
        return id;
    }

    private static void avviso(JdbcTemplate jdbc, UUID richiesta, UUID contatto, UUID destinatario, String tipo) {
        jdbc.update("""
                insert into comunicazioni_avvisi_operativi
                    (id, richiesta_id, contatto_id, destinatario_id, tipo, registrato_il)
                values (?, ?, ?, ?, ?, now())
                """, UUID.randomUUID(), richiesta, contatto, destinatario, tipo);
    }

    private static String databaseVuoto() {
        String nome = "picus_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(sorgente(POSTGRES.getJdbcUrl())).execute("create database " + nome);
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + nome;
    }

    private static Flyway flyway(String url, String versioneObiettivo) {
        FluentConfiguration configurazione = Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration", "classpath:db/postgresql");
        if (versioneObiettivo != null) {
            configurazione.target(versioneObiettivo);
        }
        return configurazione.load();
    }

    private static DriverManagerDataSource sorgente(String jdbcUrl) {
        return new DriverManagerDataSource(jdbcUrl, POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
