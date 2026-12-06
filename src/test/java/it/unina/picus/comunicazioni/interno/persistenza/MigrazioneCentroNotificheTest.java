package it.unina.picus.comunicazioni.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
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

import it.unina.picus.shared.PostgresqlDiProva;

/** La V54 conserva gli avvisi già registrati come letti, ne completa i riferimenti e vincola la forma delle notifiche. */
@Testcontainers
@DisplayName("Migrazione del centro notifiche su database PostgreSQL esistente")
class MigrazioneCentroNotificheTest {

    private static final Instant REGISTRATO = Instant.parse("2026-10-01T09:30:00Z");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresqlDiProva.IMMAGINE);

    @Test
    @DisplayName("Gli avvisi storici restano consultabili, valgono come letti e ricevono misura e comune")
    void avvisiStoriciLettiEConRiferimenti() {
        String url = databaseVuoto();
        JdbcTemplate jdbc = new JdbcTemplate(sorgente(url));
        flyway(url, "51").migrate();
        UUID titolare = account(jdbc, "OPT");
        UUID erogatore = account(jdbc, "OPT");
        Map<String, Object> misura = jdbc.queryForMap("select id, nome from catalogo_misure order by id limit 1");
        UUID richiesta = richiesta(jdbc, titolare, (Long) misura.get("id"));
        UUID contatto = UUID.randomUUID();
        jdbc.update("""
                insert into richieste_contatti_disponibilita
                    (id, richiesta_id, erogatore_id, ambito, nome_misura, inviato_il, esito)
                values (?, ?, ?, 'STESSO_COMUNE', 'Misura sintetica', ?, 'IN_ATTESA')
                """, contatto, richiesta, erogatore, Timestamp.from(REGISTRATO));
        UUID disponibilita = UUID.randomUUID();
        jdbc.update("""
                insert into comunicazioni_avvisi_operativi
                    (id, richiesta_id, contatto_id, destinatario_id, tipo, registrato_il)
                values (?, ?, ?, ?, 'RICHIESTA_DISPONIBILITA', ?)
                """, disponibilita, richiesta, contatto, erogatore, Timestamp.from(REGISTRATO));

        assertThat(flyway(url, null).migrate().success).isTrue();

        Map<String, Object> avviso = jdbc.queryForMap("""
                select letta_il, registrato_il, nome_misura, comune_codice
                  from comunicazioni_avvisi_operativi where id = ?
                """, disponibilita);
        assertThat(avviso.get("letta_il")).isEqualTo(avviso.get("registrato_il"));
        assertThat(avviso.get("nome_misura")).isEqualTo(misura.get("nome"));
        assertThat(avviso.get("comune_codice")).isEqualTo("napoli");
    }

    @Test
    @DisplayName("Ogni tipo ha i suoi riferimenti: comunicazione, trimestre o pratica, mai mescolati")
    void formaDelleNotifiche() {
        String url = databaseVuoto();
        JdbcTemplate jdbc = new JdbcTemplate(sorgente(url));
        flyway(url, null).migrate();
        UUID banco = account(jdbc, "BANCO");
        UUID opt = account(jdbc, "OPT");
        UUID richiesta = richiesta(jdbc, opt, jdbc.queryForObject("select min(id) from catalogo_misure", Long.class));

        notifica(jdbc, banco, "SCHEDE_TRIMESTRE_COMPLETE", null, 2026, 3);
        notifica(jdbc, banco, "RISPOSTA_DISPONIBILE", richiesta, null, null);
        assertThatThrownBy(() -> notifica(jdbc, banco, "SCHEDE_TRIMESTRE_COMPLETE", null, 2026, 3))
                .as("una sola per trimestre e destinatario").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> notifica(jdbc, banco, "SCHEDE_TRIMESTRE_COMPLETE", null, 2026, 5))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> notifica(jdbc, banco, "SCHEDE_TRIMESTRE_COMPLETE", null, 2026, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> notifica(jdbc, banco, "SCHEDE_TRIMESTRE_COMPLETE", richiesta, 2026, 2))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> notifica(jdbc, banco, "RISPOSTA_DISPONIBILE", null, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> notifica(jdbc, opt, "COMUNICAZIONE_RICEVUTA", null, null, null))
                .as("senza comunicazione").isInstanceOf(DataIntegrityViolationException.class);
        notifica(jdbc, opt, "RICHIESTA_RIFIUTATA", richiesta, null, null);
        assertThatThrownBy(() -> notifica(jdbc, opt, "RICHIESTA_RIFIUTATA", richiesta, null, null))
                .as("un solo rifiuto per destinatario").isInstanceOf(DataIntegrityViolationException.class);
    }

    private static void notifica(JdbcTemplate jdbc, UUID destinatario, String tipo, UUID richiesta, Integer anno,
            Integer trimestre) {
        jdbc.update("""
                insert into comunicazioni_avvisi_operativi
                    (id, richiesta_id, destinatario_id, tipo, registrato_il, anno, trimestre)
                values (?, ?, ?, ?, now(), ?, ?)
                """, UUID.randomUUID(), richiesta, destinatario, tipo, anno, trimestre);
    }

    private static UUID account(JdbcTemplate jdbc, String ruolo) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, 'accesso-non-previsto-nei-test', 'Account sintetico', ?, 'ATTIVO')
                """, id, id + "@picus.test", ruolo);
        if ("OPT".equals(ruolo)) {
            jdbc.update("""
                    insert into utenze_profili_opt (account_id, codice_struttura, comune_codice)
                    values (?, ?, 'napoli')
                    """, id, "S-" + id.toString().substring(0, 8));
        }
        return id;
    }

    private static UUID richiesta(JdbcTemplate jdbc, UUID titolare, long misura) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario,
                                       description, inviata_il, stato)
                values (?, ?, ?, 'napoli', 'PERSONA', 'Descrizione sintetica', ?, 'PRESA_IN_CARICO')
                """, id, titolare, misura, Timestamp.from(REGISTRATO));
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

    private static String databaseVuoto() {
        String nome = "picus_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(sorgente(POSTGRES.getJdbcUrl())).execute("create database " + nome);
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + nome;
    }

    private static DriverManagerDataSource sorgente(String jdbcUrl) {
        return new DriverManagerDataSource(jdbcUrl, POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
