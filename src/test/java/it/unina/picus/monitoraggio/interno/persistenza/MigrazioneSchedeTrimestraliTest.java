package it.unina.picus.monitoraggio.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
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
 * Un database fermo al monitoraggio a categorie, con schede, conteggi e rettifiche aperte, passa al modello del
 * committente: i vecchi dati di prova spariscono, le regole delle rettifiche restano.
 */
@Testcontainers
@DisplayName("Migrazione del monitoraggio al modello del committente su database PostgreSQL esistente")
class MigrazioneSchedeTrimestraliTest {

    /** Ultima versione di main con le schede a categorie e la rimozione delle fasce delle OPT. */
    private static final String MONITORAGGIO_A_CATEGORIE = "66";
    private static final String[] TABELLE_RIMOSSE = {
        "monitoraggio_conteggi_scheda", "monitoraggio_schede_operatore", "monitoraggio_conteggi_opt",
        "monitoraggio_configurazioni_trimestre", "monitoraggio_voci_versione_categorie",
        "monitoraggio_versioni_categorie", "monitoraggio_categorie", "monitoraggio_configurazione",
        "monitoraggio_rettifiche_schede"
    };

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresqlDiProva.IMMAGINE);

    @Test
    @DisplayName("Da V66 all'ultima versione le schede a categorie lasciano il posto alla scheda unica")
    void schedeACategorieSostituite() {
        String nome = "picus_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(sorgente(POSTGRES.getJdbcUrl())).execute("create database " + nome);
        String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + nome;
        JdbcTemplate jdbc = new JdbcTemplate(sorgente(url));
        flyway(url, MONITORAGGIO_A_CATEGORIE).migrate();
        UUID operatore = account(jdbc, "OPERATORE");
        jdbc.update("""
                insert into utenze_profili_operatore (account_id, tipologia, comune_codice)
                values (?, 'INTERNO_BANCO', 'napoli')
                """, operatore);
        UUID opt = account(jdbc, "OPT");
        jdbc.update("""
                insert into utenze_profili_opt (account_id, codice_struttura, comune_codice)
                values (?, ?, 'napoli')
                """, opt, "S-" + opt.toString().substring(0, 8));
        UUID scheda = UUID.randomUUID();
        jdbc.update("""
                insert into monitoraggio_schede_operatore (id, operatore_id, anno, trimestre, inviata_il,
                    versione_tracciato, ore, scala_ore, costo_orario_lordo, scala_costo_orario_lordo,
                    versione_categorie_id, numero_versione, rettificata_il)
                values (?, ?, 2026, 3, now(), '0.1', 120, 0, 18.50, 2,
                    '00000000-0000-0000-0000-000000000001', 2, now())
                """, scheda, operatore);
        jdbc.update("insert into monitoraggio_conteggi_scheda (scheda_id, categoria, valore) values (?, 'NUCLEI', 4)",
                scheda);
        long misura = jdbc.queryForObject("select id from catalogo_misure order by id limit 1", Long.class);
        jdbc.update("""
                insert into monitoraggio_conteggi_opt (id, opt_id, anno, trimestre, misura_id, voce, valore,
                    aggiornato_il)
                values (?, ?, 2026, 3, ?, 'NUCLEI', 7, now())
                """, UUID.randomUUID(), opt, misura);
        jdbc.update("update monitoraggio_configurazione set correzioni_abilitate = true, versione_record = 3 where id = 1");
        jdbc.update("update monitoraggio_rettifiche_schede set correzioni_abilitate = true, versione_record = 5"
                + " where id = 1");

        assertThat(flyway(url, null).migrate().success).isTrue();

        for (String tabella : TABELLE_RIMOSSE) {
            assertThat(jdbc.queryForObject("select to_regclass(?) is null", Boolean.class, tabella))
                    .as(tabella).isTrue();
        }
        assertThat(jdbc.queryForObject("select count(*) from monitoraggio_schede", Long.class)).isZero();
        Map<String, Object> regoleOpt = jdbc.queryForMap(
                "select correzioni_abilitate, versione_record from monitoraggio_finestre_rettifica where tipo = 'OPT'");
        Map<String, Object> regoleOperatori = jdbc.queryForMap("select correzioni_abilitate, versione_record"
                + " from monitoraggio_finestre_rettifica where tipo = 'OPERATORE'");
        assertThat(regoleOpt).containsEntry("correzioni_abilitate", true).containsEntry("versione_record", 3L);
        assertThat(regoleOperatori).containsEntry("correzioni_abilitate", true).containsEntry("versione_record", 5L);
        assertThat(jdbc.queryForObject("select count(*) from monitoraggio_finestre_rettifica", Long.class))
                .isEqualTo(2L);
        jdbc.update("""
                insert into monitoraggio_schede (id, autore_id, tipo, anno, trimestre, inviata_il,
                    nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne, uomini, eta_minori,
                    eta_18_29, eta_30_64, eta_da_65, disabilita, paesi_terzi, stranieri_minoranze, senza_dimora)
                values (?, ?, 'OPT', 2026, 3, now(), 4, 2, 1, 3, 2, 1, 1, 2, 1, 1, 0, 1, 0)
                """, UUID.randomUUID(), opt);
        assertThat(jdbc.queryForObject("select count(*) from monitoraggio_schede where autore_id = ?", Long.class, opt))
                .isEqualTo(1L);
    }

    private static UUID account(JdbcTemplate jdbc, String ruolo) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, 'accesso-non-previsto-nei-test', ?, ?, 'ATTIVO')
                """, id, id + "@picus.test", ruolo + " sintetico", ruolo);
        return id;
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
