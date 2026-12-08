package it.unina.picus.utenze.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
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
 * V66 su un database già in uso: la colonna tema di V53, che conteneva l'aspetto, diventa aspetto senza perdere le
 * scelte degli account (DISPOSITIVO diventa AUTOMATICO) e la nuova colonna tema parte da Pinguini alla Fragola.
 */
@Testcontainers
@DisplayName("Migrazione V66 di tema e aspetto su database PostgreSQL esistente")
class MigrazioneTemaEAspettoTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresqlDiProva.IMMAGINE);

    @Test
    @DisplayName("da V65 ogni account tiene il suo aspetto e riceve il tema Pinguini alla Fragola")
    void sceltePreservate() {
        String url = databaseVuoto();
        JdbcTemplate jdbc = new JdbcTemplate(sorgente(url));
        flyway(url, "65").migrate();
        var dati = new DatiSintetici(jdbc);
        UUID chiaro = dati.banco("Banco chiaro");
        UUID scuro = dati.opt("OPT scura", "napoli");
        UUID dispositivo = dati.banco("Banco come il dispositivo");
        jdbc.update("update utenze_account set tema = 'SCURO' where id = ?", scuro);
        jdbc.update("update utenze_account set tema = 'DISPOSITIVO' where id = ?", dispositivo);

        assertThat(flyway(url, null).migrate().success).isTrue();

        assertThat(scelta(jdbc, chiaro)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
        assertThat(scelta(jdbc, scuro)).containsExactly("PINGUINI_ALLA_FRAGOLA", "SCURO");
        assertThat(scelta(jdbc, dispositivo)).containsExactly("PINGUINI_ALLA_FRAGOLA", "AUTOMATICO");
    }

    @Test
    @DisplayName("un account nuovo parte da Pinguini alla Fragola chiaro e i vincoli controllano la forma dei codici")
    void predefinitiEVincoli() {
        String url = databaseVuoto();
        JdbcTemplate jdbc = new JdbcTemplate(sorgente(url));
        flyway(url, null).migrate();
        UUID account = new DatiSintetici(jdbc).banco("Banco nuovo");

        assertThat(scelta(jdbc, account)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
        assertThat(jdbc.queryForList("""
                select conname from pg_constraint
                where conrelid = 'utenze_account'::regclass
                  and conname in ('ck_utenze_account_tema', 'ck_utenze_account_aspetto')
                order by conname
                """, String.class)).containsExactly("ck_utenze_account_aspetto", "ck_utenze_account_tema");
        jdbc.update("update utenze_account set tema = 'BANCO_ALIMENTARE', aspetto = 'AUTOMATICO' where id = ?",
                account);
        assertThat(scelta(jdbc, account)).containsExactly("BANCO_ALIMENTARE", "AUTOMATICO");
        assertThatThrownBy(() -> jdbc.update("update utenze_account set tema = 'banco' where id = ?", account))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update utenze_account set aspetto = 'scuro' where id = ?", account))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static List<String> scelta(JdbcTemplate jdbc, UUID account) {
        return jdbc.queryForObject("select tema, aspetto from utenze_account where id = ?",
                (riga, n) -> List.of(riga.getString("tema"), riga.getString("aspetto")), account);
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
