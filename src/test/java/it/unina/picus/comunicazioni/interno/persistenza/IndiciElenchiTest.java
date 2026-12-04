package it.unina.picus.comunicazioni.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
 * scorrere tutta la tabella, e così i codici dichiarati in un trimestre da tutte le OPT: l'indice per OPT di V24
 * non serve alle letture del Banco, che filtrano per periodo.
 */
@Testcontainers
@DisplayName("Indici degli elenchi su PostgreSQL con dati sintetici")
class IndiciElenchiTest {

    private static final String PAGINA_INVIATE = """
            explain select * from comunicazioni order by inviata_il desc, id offset 0 limit 20
            """;
    private static final String CODICI_DICHIARATI = """
            explain select distinct voce from monitoraggio_conteggi_opt
            where anno = 2050 and trimestre = 2 order by voce
            """;
    private static final Pattern COSTO_TOTALE = Pattern.compile("cost=[0-9.]+[.][.]([0-9.]+)");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresqlDiProva.IMMAGINE);

    @Test
    @DisplayName("Dopo l'aggiornamento gli elenchi usano gli indici e l'indice ridondante non c'è più")
    void elenchiConIndici() {
        String nome = "picus_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(sorgente(POSTGRES.getJdbcUrl())).execute("create database " + nome);
        String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + nome;
        JdbcTemplate jdbc = new JdbcTemplate(sorgente(url));
        flyway(url, "40").migrate();
        popola(jdbc);

        assertThat(piano(jdbc, PAGINA_INVIATE)).contains("Seq Scan on comunicazioni");
        String codiciPrima = piano(jdbc, CODICI_DICHIARATI);
        assertThat(codiciPrima).contains("Seq Scan on monitoraggio_conteggi_opt");

        assertThat(flyway(url, null).migrate().success).isTrue();
        jdbc.execute("analyze");

        assertThat(piano(jdbc, PAGINA_INVIATE)).contains("comunicazioni_inviata_il_idx")
                .doesNotContain("Seq Scan");
        String codiciDopo = piano(jdbc, CODICI_DICHIARATI);
        assertThat(codiciDopo).contains("idx_monitoraggio_conteggi_opt_anno_trim_voce").doesNotContain("Seq Scan");
        assertThat(costo(codiciDopo)).as("piano prima:%n%s%npiano dopo:%n%s", codiciPrima, codiciDopo)
                .isLessThan(costo(codiciPrima));
        assertThat(indici(jdbc, "comunicazioni")).contains("comunicazioni_mittente_idx");
        assertThat(indici(jdbc, "monitoraggio_conteggi_opt"))
                .doesNotContain("idx_monitoraggio_conteggi_opt_periodo");
    }

    /** 50.000 comunicazioni di due mittenti e 100.000 conteggi di 40 OPT, tutti sintetici. */
    private static void popola(JdbcTemplate jdbc) {
        var dati = new DatiSintetici(jdbc);
        UUID banco = dati.banco("Banco sintetico");
        UUID secondoBanco = dati.banco("Secondo banco sintetico");
        long misura = dati.misura("M01");
        jdbc.update("""
                insert into comunicazioni (id, mittente_id, titolo, testo, tipo_destinatari, inviata_il, genere)
                select gen_random_uuid(), case when n % 2 = 0 then ? else ? end, 'Oggetto ' || n, 'Testo sintetico',
                       'TUTTE_LE_OPT', timestamptz '2020-01-01 00:00:00+00' + n * interval '1 hour', 'COMUNICAZIONE'
                from generate_series(1, 50000) n
                """, banco, secondoBanco);
        for (int i = 1; i <= 40; i++) {
            UUID opt = dati.opt("OPT sintetica " + i, "napoli");
            jdbc.update("""
                    insert into monitoraggio_conteggi_opt (id, opt_id, anno, trimestre, misura_id, voce, valore, aggiornato_il)
                    select gen_random_uuid(), ?, a, t, ?, 'V' || v, v, now()
                    from generate_series(2026, 2050) a, generate_series(1, 4) t, generate_series(1, 25) v
                    """, opt, misura);
        }
        jdbc.execute("analyze");
    }

    private static String piano(JdbcTemplate jdbc, String query) {
        return String.join("\n", jdbc.queryForList(query, String.class));
    }

    /** Costo totale stimato dal planner per il nodo radice del piano. */
    private static double costo(String piano) {
        Matcher costo = COSTO_TOTALE.matcher(piano);
        assertThat(costo.find()).as("costo nel piano: %s", piano).isTrue();
        return Double.parseDouble(costo.group(1));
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
