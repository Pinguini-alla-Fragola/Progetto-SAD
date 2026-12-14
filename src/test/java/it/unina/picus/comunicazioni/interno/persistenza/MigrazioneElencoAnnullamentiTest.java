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

/**
 * Gli avvisi di annullamento già registrati ricevono destinatario, invio, OPT e appuntamento della richiesta (V68),
 * così l'elenco li filtra e li cerca come quelli nuovi; gli altri avvisi restano senza.
 */
@Tag("integrazione")
@DisplayName("Migrazione dei riferimenti dell'elenco degli annullamenti su database PostgreSQL esistente")
class MigrazioneElencoAnnullamentiTest {

    private static final Instant INVIATA = Instant.parse("2026-10-01T09:00:00Z");
    private static final Instant APPUNTAMENTO = Instant.parse("2026-11-28T16:36:00Z");

    @Test
    @DisplayName("Da V66 all'ultima versione gli avvisi storici hanno i riferimenti, compreso l'appuntamento saltato")
    void avvisiStoriciConRiferimenti() {
        var database = PostgresqlCondiviso.databaseAllaVersione("66");
        JdbcTemplate jdbc = database.jdbc();
        UUID opt = opt(jdbc, "OPT sintetica");
        UUID erogatore = opt(jdbc, "OPT erogatrice");
        long misura = jdbc.queryForObject("select id from catalogo_misure order by id limit 1", Long.class);
        UUID senzaAppuntamento = UUID.randomUUID();
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario, persone_nucleo,
                                       description, inviata_il, stato, stato_prima_annullamento)
                values (?, ?, ?, 'napoli', 'NUCLEO', 2, 'Descrizione sintetica', ?, 'ANNULLATA', 'CREATA')
                """, senzaAppuntamento, opt, misura, Timestamp.from(INVIATA));
        UUID conAppuntamento = UUID.randomUUID();
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario, inviata_il,
                                       stato, stato_prima_annullamento, erogatore_id, erogatore_ambito,
                                       accordo_modalita, accordo_data_ora, accordo_luogo, accordo_nome_referente,
                                       accordo_cognome_referente, accordo_telefono_referente)
                values (?, ?, ?, 'napoli', 'PERSONA', ?, 'ANNULLATA', 'CONFERMATA', ?, 'STESSO_COMUNE',
                        'IN_PRESENZA', ?, 'Sede di esempio', 'Nome', 'Cognome', '+39 000 0000000')
                """, conAppuntamento, opt, misura, Timestamp.from(INVIATA), erogatore, Timestamp.from(APPUNTAMENTO));
        UUID primo = avviso(jdbc, senzaAppuntamento, opt, "RICHIESTA_ANNULLATA");
        UUID secondo = avviso(jdbc, conAppuntamento, erogatore, "RICHIESTA_ANNULLATA");
        UUID rifiuto = avviso(jdbc, conAppuntamento, opt, "RICHIESTA_RIFIUTATA");

        assertThat(database.flyway(null).migrate().success).isTrue();

        Map<String, Object> nucleo = riferimenti(jdbc, primo);
        assertThat(nucleo.get("tipo_destinatario")).isEqualTo("NUCLEO");
        assertThat(((Timestamp) nucleo.get("inviata_il")).toInstant()).isEqualTo(INVIATA);
        assertThat(nucleo.get("titolare_id")).isEqualTo(opt);
        assertThat(nucleo.get("appuntamento_il")).isNull();
        Map<String, Object> saltato = riferimenti(jdbc, secondo);
        assertThat(saltato.get("tipo_destinatario")).isEqualTo("PERSONA");
        assertThat(((Timestamp) saltato.get("appuntamento_il")).toInstant()).isEqualTo(APPUNTAMENTO);
        assertThat(riferimenti(jdbc, rifiuto).get("tipo_destinatario")).isNull();
    }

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

    private static UUID avviso(JdbcTemplate jdbc, UUID richiesta, UUID destinatario, String tipo) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into comunicazioni_avvisi_operativi (id, richiesta_id, destinatario_id, tipo, registrato_il)
                values (?, ?, ?, ?, now())
                """, id, richiesta, destinatario, tipo);
        return id;
    }

    private static Map<String, Object> riferimenti(JdbcTemplate jdbc, UUID avviso) {
        return jdbc.queryForMap("""
                select tipo_destinatario, inviata_il, titolare_id, appuntamento_il
                  from comunicazioni_avvisi_operativi where id = ?
                """, avviso);
    }
}
