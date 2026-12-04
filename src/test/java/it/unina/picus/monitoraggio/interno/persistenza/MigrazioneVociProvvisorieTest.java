package it.unina.picus.monitoraggio.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Aggiornamento di un database esistente: la versione LEGACY v0.1 di TM-OP-01 riceve le voci che il modulo
 * delle schede mostrava nel regime transitorio, mentre quella di TM-OPT-01 resta com'era.
 */
@Testcontainers
@DisplayName("Migrazione delle voci provvisorie su database PostgreSQL esistente")
class MigrazioneVociProvvisorieTest {

    private static final String LEGACY_SCHEDE = "00000000-0000-0000-0000-000000000001";
    private static final String LEGACY_OPT = "00000000-0000-0000-0000-000000000002";

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresqlDiProva.IMMAGINE);

    private record Voce(String codice, String descrizione, String definizione, int ordine) {}

    @Test
    @DisplayName("Le schede ricevono le categorie attive con la definizione e l'ordine del modulo provvisorio")
    void vociProvvisorieDelleSchede() {
        String nome = "picus_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(sorgente(POSTGRES.getJdbcUrl())).execute("create database " + nome);
        String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + nome;
        JdbcTemplate jdbc = new JdbcTemplate(sorgente(url));
        flyway(url, "34").migrate();
        jdbc.update("update monitoraggio_categorie set attiva = false where codice = 'NUCLEI_FAMILIARI'");
        List<Voce> vociOptPrima = voci(jdbc, LEGACY_OPT);

        assertThat(flyway(url, null).migrate().success).isTrue();

        String definizione = "Categoria provvisoria del tracciato v0.1.";
        assertThat(voci(jdbc, LEGACY_SCHEDE)).containsExactly(
                new Voce("ANZIANI", "Anziani raggiunti", definizione, 0),
                new Voce("MINORI", "Minori raggiunti", definizione, 1),
                new Voce("PERSONE_RAGGIUNTE", "Persone raggiunte nel trimestre", definizione, 2));
        assertThat(voci(jdbc, LEGACY_OPT)).hasSize(4).isEqualTo(vociOptPrima);
    }

    private static List<Voce> voci(JdbcTemplate jdbc, String versione) {
        return jdbc.query("""
                select codice, descrizione, definizione, ordine from monitoraggio_voci_versione_categorie
                where versione_id = cast(? as uuid) order by ordine, codice
                """, (riga, i) -> new Voce(riga.getString("codice"), riga.getString("descrizione"),
                riga.getString("definizione"), riga.getInt("ordine")), versione);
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
