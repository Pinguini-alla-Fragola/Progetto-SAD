package it.unina.picus.comunicazioni.interno.persistenza;

import org.junit.jupiter.api.Tag;
import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.shared.PostgresqlCondiviso;

/** Gli avvisi di annullamento già registrati ricevono misura e comune della richiesta, gli altri restano vuoti. */
@Tag("integrazione")
@DisplayName("Migrazione dei riferimenti negli avvisi di annullamento su database PostgreSQL esistente")
class MigrazioneRiferimentiAvvisiTest {

    @Test
    @DisplayName("Da V32 all'ultima versione gli avvisi storici diventano ricercabili per misura e comune")
    void avvisiStoriciConMisuraEComune() {
        var database = PostgresqlCondiviso.databaseAllaVersione("32");
        JdbcTemplate jdbc = database.jdbc();
        UUID opt = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, 'accesso-non-previsto-nei-test', 'OPT sintetica', 'OPT', 'ATTIVO')
                """, opt, opt + "@picus.test");
        jdbc.update("insert into utenze_profili_opt (account_id, codice_struttura, comune_codice) values (?, ?, 'napoli')",
                opt, "S-" + opt.toString().substring(0, 8));
        Map<String, Object> misura = jdbc.queryForMap("select id, nome from catalogo_misure order by id limit 1");
        UUID richiesta = UUID.randomUUID();
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario,
                                       description, inviata_il, stato)
                values (?, ?, ?, 'napoli', 'PERSONA', 'Descrizione sintetica', ?, 'CREATA')
                """, richiesta, opt, misura.get("id"), Timestamp.from(Instant.parse("2026-10-01T09:00:00Z")));
        UUID annullamento = UUID.randomUUID();
        jdbc.update("""
                insert into comunicazioni_avvisi_operativi (id, richiesta_id, destinatario_id, tipo, registrato_il)
                values (?, ?, ?, 'RICHIESTA_ANNULLATA', now())
                """, annullamento, richiesta, opt);

        assertThat(database.flyway(null).migrate().success).isTrue();

        Map<String, Object> avviso = jdbc.queryForMap(
                "select nome_misura, comune_codice from comunicazioni_avvisi_operativi where id = ?", annullamento);
        assertThat(avviso.get("nome_misura")).isEqualTo(misura.get("nome"));
        assertThat(avviso.get("comune_codice")).isEqualTo("napoli");
    }
}
