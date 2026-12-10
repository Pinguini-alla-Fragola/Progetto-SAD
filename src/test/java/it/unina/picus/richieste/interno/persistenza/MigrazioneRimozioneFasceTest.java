package it.unina.picus.richieste.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Test di integrazione della #327 sulla migrazione V66, che elimina le fasce di disponibilità delle OPT (#443).
 *
 * Criterio 5 della #264: modificare o rimuovere una fascia non altera un accordo già confermato. La V49 lo
 * prometteva perché l'accordo non riferisce la fascia, la V66 lo ripete quando toglie la tabella. Qui si prova
 * l'aggiornamento di un database esistente: Flyway porta lo schema a V65, si scrivono fasce delle quattro
 * ricorrenze, un accordo già confermato e una pratica ancora In programmazione, poi si migra all'ultima versione.
 *
 * Oracolo: dopo l'aggiornamento la tabella delle fasce non c'è più, la riga dell'accordo è identica a quella
 * scritta prima, la pratica In programmazione resta senza accordo, le offerte delle OPT restano con il loro stato
 * e la migrazione non genera avvisi.
 *
 * Esecuzione: tag task-327; richiede Docker attivo per PostgreSQL 17.
 */
@Testcontainers
@Tag("task-327")
@DisplayName("#327 Migrazione V66: rimozione delle fasce su un database con accordi già confermati")
class MigrazioneRimozioneFasceTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresqlDiProva.IMMAGINE);

    private static final String SELEZIONE_RIGA = """
            select stato, erogatore_id, erogatore_ambito, accordo_modalita, accordo_data_ora, accordo_luogo,
                   accordo_nome_referente, accordo_cognome_referente, accordo_telefono_referente, accordo_link
            from richieste where id = ?
            """;

    private static final Instant INVIO = Instant.parse("2030-01-10T09:00:00Z");

    @Test
    @DisplayName("Da V65 l'aggiornamento toglie le fasce e lascia identici accordi, pratiche e offerte")
    void daV65AccordiEOfferteConservati() {
        String url = databaseVuoto();
        JdbcTemplate jdbc = new JdbcTemplate(sorgente(url));
        flyway(url, "65").migrate();
        long misura = jdbc.queryForObject("select id from catalogo_misure where codice = 'M01'", Long.class);
        UUID titolare = opt(jdbc, "OPT titolare");
        UUID erogatrice = opt(jdbc, "OPT erogatrice");
        UUID ritirata = opt(jdbc, "OPT con offerta ritirata");
        offerta(jdbc, erogatrice, misura, true);
        offerta(jdbc, ritirata, misura, false);
        fasceDelleQuattroRicorrenze(jdbc, erogatrice, misura);
        fasceDelleQuattroRicorrenze(jdbc, ritirata, misura);
        UUID confermata = confermata(jdbc, titolare, erogatrice, misura);
        UUID inProgrammazione = inProgrammazione(jdbc, titolare, erogatrice, misura);
        assertThat(jdbc.queryForObject("select count(*) from catalogo_fasce_offerta", Integer.class)).isEqualTo(8);
        Map<String, Object> accordoPrima = jdbc.queryForMap(SELEZIONE_RIGA, confermata);
        Map<String, Object> inProgrammazionePrima = jdbc.queryForMap(SELEZIONE_RIGA, inProgrammazione);

        assertThat(flyway(url, null).migrate().success).isTrue();

        assertThat(jdbc.queryForObject("select to_regclass('catalogo_fasce_offerta') is null", Boolean.class))
            .as("tabella delle fasce eliminata").isTrue();
        assertThat(jdbc.queryForMap(SELEZIONE_RIGA, confermata)).as("accordo confermato").isEqualTo(accordoPrima);
        assertThat(jdbc.queryForMap(SELEZIONE_RIGA, inProgrammazione)).as("pratica in programmazione")
            .isEqualTo(inProgrammazionePrima)
            .containsEntry("accordo_modalita", null);
        assertThat(statoOfferta(jdbc, erogatrice, misura)).as("offerta attiva").isTrue();
        assertThat(statoOfferta(jdbc, ritirata, misura)).as("offerta ritirata").isFalse();
        assertThat(jdbc.queryForObject("select count(*) from comunicazioni_avvisi_operativi", Integer.class))
            .as("nessun avviso generato dalla migrazione").isZero();
    }

    @Test
    @DisplayName("Da V65 senza fasce né accordi l'aggiornamento riesce e lo schema finale non parla di fasce")
    void daV65SenzaDati() {
        String url = databaseVuoto();
        JdbcTemplate jdbc = new JdbcTemplate(sorgente(url));
        flyway(url, "65").migrate();

        assertThat(flyway(url, null).migrate().success).isTrue();

        assertThat(jdbc.queryForList("""
                select table_name || '.' || column_name from information_schema.columns
                where table_schema = current_schema()
                  and (column_name like '%fasc%' or column_name like '%ricorrenz%' or column_name like '%occorrenz%')
                """, String.class)).isEmpty();
    }

    // ------------------------------------------------------------------ dati sullo schema V65

    /** Account e profilo OPT con le sole colonne obbligatorie a V65. */
    private static UUID opt(JdbcTemplate jdbc, String nome) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, 'accesso-non-previsto-nei-test', ?, 'OPT', 'ATTIVO')
                """, id, id + "@picus.test", nome);
        jdbc.update("insert into utenze_profili_opt (account_id, codice_struttura, comune_codice) values (?, ?, 'napoli')",
            id, "S-" + id.toString().substring(0, 8));
        return id;
    }

    private static void offerta(JdbcTemplate jdbc, UUID opt, long misura, boolean attiva) {
        jdbc.update("insert into catalogo_offerte_opt (opt_id, misura_id, attiva) values (?, ?, ?)", opt, misura, attiva);
    }

    /** Una fascia per ricorrenza, come le pubblicava la OPT prima della #443. */
    private static void fasceDelleQuattroRicorrenze(JdbcTemplate jdbc, UUID opt, long misura) {
        String sql = """
                insert into catalogo_fasce_offerta
                    (opt_id, misura_id, ricorrenza, giorni_settimana, ora_inizio, ora_fine, modalita, valida_dal, valida_al)
                values (?, ?, ?, ?, cast(? as time), cast(? as time), ?, cast(? as date), cast(? as date))
                """;
        jdbc.update(sql, opt, misura, "GIORNALIERA", 0, "08:00", "09:00", "A_DISTANZA", "2030-01-01", null);
        jdbc.update(sql, opt, misura, "SETTIMANALE", 5, "09:00", "12:00", "IN_PRESENZA", "2030-01-01", null);
        jdbc.update(sql, opt, misura, "MENSILE", 0, "15:00", "17:00", "IN_PRESENZA", "2030-01-31", "2030-12-31");
        jdbc.update(sql, opt, misura, "TRIMESTRALE", 0, "10:00", "11:00", "IN_PRESENZA", "2030-02-15", null);
    }

    private static UUID confermata(JdbcTemplate jdbc, UUID titolare, UUID erogatore, long misura) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario, inviata_il, stato,
                                       erogatore_id, erogatore_ambito, accordo_modalita, accordo_data_ora, accordo_luogo,
                                       accordo_nome_referente, accordo_cognome_referente, accordo_telefono_referente)
                values (?, ?, ?, 'napoli', 'PERSONA', ?, 'CONFERMATA', ?, 'STESSO_COMUNE', 'IN_PRESENZA', ?,
                        'Sede di prova, via Sintetica 1', 'Referente', 'Sintetico', '+39 081 000 0000')
                """, id, titolare, misura, Timestamp.from(INVIO), erogatore,
            Timestamp.from(Instant.parse("2030-01-14T08:30:00.123456Z")));
        return id;
    }

    private static UUID inProgrammazione(JdbcTemplate jdbc, UUID titolare, UUID erogatore, long misura) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario, inviata_il, stato,
                                       erogatore_id, erogatore_ambito)
                values (?, ?, ?, 'napoli', 'PERSONA', ?, 'IN_PROGRAMMAZIONE', ?, 'STESSO_COMUNE')
                """, id, titolare, misura, Timestamp.from(INVIO), erogatore);
        return id;
    }

    private static boolean statoOfferta(JdbcTemplate jdbc, UUID opt, long misura) {
        return jdbc.queryForObject("select attiva from catalogo_offerte_opt where opt_id = ? and misura_id = ?",
            Boolean.class, opt, misura);
    }

    // ------------------------------------------------------------------ database e Flyway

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
