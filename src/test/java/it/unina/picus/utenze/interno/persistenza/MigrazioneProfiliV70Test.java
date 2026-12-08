package it.unina.picus.utenze.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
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
 * Aggiornamento a V70 di un database già in uso: gli operatori esistenti ricevono nome e cognome dal nome
 * dell'account, diviso al primo spazio quando le due parti entrano nelle colonne; telefono ed email del referente di
 * un'OPT richiedono il suo nome.
 */
@Testcontainers
@DisplayName("V70 · nome e cognome degli operatori, recapiti del referente")
class MigrazioneProfiliV70Test {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresqlDiProva.IMMAGINE);

    private String url;
    private JdbcTemplate jdbc;
    private DatiSintetici dati;

    @BeforeEach
    void portaAV66() {
        String database = "verifica_v70_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(sorgente(POSTGRES.getJdbcUrl())).execute("create database " + database);
        url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + database;
        jdbc = new JdbcTemplate(sorgente(url));
        dati = new DatiSintetici(jdbc);
        flyway("66").migrate();
    }

    @Test
    @DisplayName("Il nome dell'account si divide al primo spazio; un nome di una parola resta senza cognome")
    void divideIlNomeDegliOperatori() {
        UUID composto = dati.operatore("Salvatore Di Costanzo", "INTERNO_BANCO", "napoli", false);
        UUID semplice = dati.operatore("Operatore", "INTERNO_BANCO", "napoli", false);

        flyway("70").migrate();

        assertThat(nome(composto)).containsEntry("nome", "Salvatore").containsEntry("cognome", "Di Costanzo");
        assertThat(nome(semplice)).containsEntry("nome", null).containsEntry("cognome", null);
    }

    @Test
    @DisplayName("Un nome che diviso al primo spazio non entra nelle colonne resta intero sull'account, senza divisione")
    void nomeStoricoTroppoLungoPerLeColonne() {
        // Ammesso prima di V70: nome e cognome fino a 100 caratteri ciascuno, salvati insieme come nome dell'account.
        String nomeAccount = "Anna Maria " + "R".repeat(96);
        UUID lungo = dati.operatore(nomeAccount, "INTERNO_BANCO", "napoli", false);
        UUID composto = dati.operatore("Salvatore Di Costanzo", "INTERNO_BANCO", "napoli", false);

        flyway("70").migrate();

        assertThat(nome(lungo)).containsEntry("nome", null).containsEntry("cognome", null);
        assertThat(jdbc.queryForObject("select nome from utenze_account where id = ?", String.class, lungo))
                .isEqualTo(nomeAccount);
        assertThat(nome(composto)).containsEntry("nome", "Salvatore").containsEntry("cognome", "Di Costanzo");
    }

    @Test
    @DisplayName("Telefono o email del referente senza il suo nome sono rifiutati dal database")
    void recapitiSoloConReferente() {
        UUID opt = dati.opt("OPT senza referente", "napoli");
        flyway("70").migrate();

        assertThatThrownBy(() -> jdbc.update(
                "update utenze_profili_opt set referente_telefono = '081 555 0123' where account_id = ?", opt))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "update utenze_profili_opt set orari_apertura = ' lun ' where account_id = ?", opt))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("""
                update utenze_profili_opt set referente_nome = 'Anna', referente_cognome = 'Russo',
                    referente_telefono = '081 555 0123', referente_email = 'anna@esempio.it'
                where account_id = ?
                """, opt);
    }

    private Map<String, Object> nome(UUID operatore) {
        return jdbc.queryForMap("select nome, cognome from utenze_profili_operatore where account_id = ?", operatore);
    }

    private Flyway flyway(String versioneObiettivo) {
        return Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration", "classpath:db/postgresql")
                .target(versioneObiettivo)
                .load();
    }

    private DriverManagerDataSource sorgente(String jdbcUrl) {
        return new DriverManagerDataSource(jdbcUrl, POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
