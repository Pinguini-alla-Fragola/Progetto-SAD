package it.unina.picus.comunicazioni.interno.persistenza;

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

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Piani di esecuzione su dati sintetici: la pagina delle comunicazioni inviate si legge da un indice invece di
 * scorrere tutta la tabella, e così le schede di un trimestre che il Banco consulta per tipo.
 */
@Testcontainers
@DisplayName("Indici degli elenchi su PostgreSQL con dati sintetici")
class IndiciElenchiTest {

    private static final String PAGINA_INVIATE = """
            explain select * from comunicazioni order by inviata_il desc, id offset 0 limit 20
            """;
    private static final String SCHEDE_DEL_TRIMESTRE = """
            explain select * from monitoraggio_schede where anno = 2050 and trimestre = 2 and tipo = 'OPT'
            """;

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresqlDiProva.IMMAGINE);

    @Test
    @DisplayName("Dopo l'aggiornamento gli elenchi usano gli indici")
    void elenchiConIndici() {
        String nome = "picus_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(sorgente(POSTGRES.getJdbcUrl())).execute("create database " + nome);
        String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + nome;
        JdbcTemplate jdbc = new JdbcTemplate(sorgente(url));
        flyway(url, "40").migrate();
        popola(jdbc);

        assertThat(piano(jdbc, PAGINA_INVIATE)).contains("Seq Scan on comunicazioni");

        assertThat(flyway(url, null).migrate().success).isTrue();
        popolaSchede(jdbc);

        assertThat(piano(jdbc, PAGINA_INVIATE)).contains("comunicazioni_inviata_il_idx")
                .doesNotContain("Seq Scan");
        assertThat(indici(jdbc, "comunicazioni")).contains("comunicazioni_mittente_idx");
        assertThat(piano(jdbc, SCHEDE_DEL_TRIMESTRE)).contains("monitoraggio_schede_trimestre_idx")
                .doesNotContain("Seq Scan");
    }

    /** 50.000 comunicazioni di due mittenti, tutte sintetiche. */
    private static void popola(JdbcTemplate jdbc) {
        var dati = new DatiSintetici(jdbc);
        UUID banco = dati.banco("Banco sintetico");
        UUID secondoBanco = dati.banco("Secondo banco sintetico");
        jdbc.update("""
                insert into comunicazioni (id, mittente_id, titolo, testo, tipo_destinatari, inviata_il, genere)
                select gen_random_uuid(), case when n % 2 = 0 then ? else ? end, 'Oggetto ' || n, 'Testo sintetico',
                       'TUTTE_LE_OPT', timestamptz '2020-01-01 00:00:00+00' + n * interval '1 hour', 'COMUNICAZIONE'
                from generate_series(1, 50000) n
                """, banco, secondoBanco);
        jdbc.execute("analyze");
    }

    /** 20.000 schede sintetiche: 200 OPT per cento trimestri, dal 2026 al 2050. */
    private static void popolaSchede(JdbcTemplate jdbc) {
        var dati = new DatiSintetici(jdbc);
        for (int i = 1; i <= 200; i++) {
            UUID opt = dati.opt("OPT sintetica " + i, "napoli");
            jdbc.update("""
                    insert into monitoraggio_schede (id, autore_id, tipo, anno, trimestre, inviata_il,
                        nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne, uomini,
                        eta_minori, eta_18_29, eta_30_64, eta_da_65, disabilita, paesi_terzi, stranieri_minoranze,
                        senza_dimora)
                    select gen_random_uuid(), ?, 'OPT', a, t, now(), 2, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0
                    from generate_series(2026, 2050) a, generate_series(1, 4) t
                    """, opt);
        }
        jdbc.execute("analyze");
    }

    private static String piano(JdbcTemplate jdbc, String query) {
        return String.join("\n", jdbc.queryForList(query, String.class));
    }

    private static List<String> indici(JdbcTemplate jdbc, String tabella) {
        return jdbc.queryForList("select indexname from pg_indexes where tablename = ?", String.class, tabella);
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
