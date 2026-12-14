package it.unina.picus.comunicazioni.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.shared.PostgresqlCondiviso;

/** Da V91 a V92: campagne, interruttore e scelte di esclusione spariscono; gli avvisi ricevono codice e consegna. */
@Tag("integrazione")
@DisplayName("Migrazione dal pixel al conteggio dei clic su database PostgreSQL esistente")
class MigrazioneClicEmailTest {

    @Test
    @DisplayName("Da V91 all'ultima versione restano avvisi, conferme e Termini; il resto della misurazione sparisce")
    void dalPixelAiClic() {
        var database = PostgresqlCondiviso.databaseAllaVersione("91");
        JdbcTemplate jdbc = database.jdbc();
        UUID banco = account(jdbc, "BANCO");
        UUID comunicazione = UUID.randomUUID();
        jdbc.update("""
                insert into comunicazioni (id, mittente_id, titolo, testo, tipo_destinatari, genere, inviata_il)
                values (?, ?, 'Prova', 'Testo sintetico', 'TUTTE_LE_OPT', 'COMUNICAZIONE', now())
                """, comunicazione, banco);
        UUID[] opt = new UUID[12];
        for (int i = 0; i < opt.length; i++) {
            opt[i] = account(jdbc, "OPT");
            jdbc.update("insert into comunicazioni_destinatari (comunicazione_id, destinatario_id, confermata_il)"
                    + " values (?, ?, case when ? then now() end)", comunicazione, opt[i], i < 3);
            jdbc.update("""
                    insert into comunicazioni_avvisi_email (comunicazione_id, destinatario_id, stato, disponibile_dal,
                                                            aggiornato_il, campagna_id, campagna_valutata)
                    values (?, ?, ?, ?, timestamptz '2026-12-01 10:00Z', md5(?::text || ':INVIO')::uuid, true)
                    """, comunicazione, opt[i], i < 10 ? "INVIATO" : "IN_CODA",
                    i < 10 ? null : Timestamp.from(Instant.parse("2026-12-02T10:00:00Z")), comunicazione);
            jdbc.update("insert into utenze_consensi (account_id, tipo, accettato, versione, scelto_il)"
                    + " values (?, 'TERMINI', true, 'v1', now()), (?, 'MISURAZIONE_APERTURE', ?, 'v1', now())",
                    opt[i], opt[i], i % 2 == 0);
        }
        jdbc.update("""
                insert into comunicazioni_aperture_campagne (campagna_id, genere, codice, creata_il, mese,
                                                             primo_passaggio_il, scade_il, invii, aperture)
                values (md5(?::text || ':INVIO')::uuid, 'COMUNICAZIONE', 'codice-sintetico', now(), date '2026-12-01',
                        now(), now() + interval '7 days', 10, 14)
                """, comunicazione);
        jdbc.update("update comunicazioni_impostazioni_misurazione set attiva = false, versione_record = 1");

        assertThat(database.flyway(null).migrate().success).isTrue();

        assertThat(jdbc.queryForObject("select count(*) from information_schema.tables where table_name in"
                + " ('comunicazioni_aperture_campagne', 'comunicazioni_impostazioni_misurazione')", Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("select count(*) from information_schema.columns where table_name ="
                + " 'comunicazioni_avvisi_email' and column_name in ('invio_id', 'invio_contato', 'campagna_id',"
                + " 'campagna_valutata')", Long.class)).isZero();
        Map<String, Object> avvisi = jdbc.queryForMap("""
                select count(*) as tutti, count(distinct codice_link) as codici,
                       count(*) filter (where codice_link ~ '^[0-9a-f]{64}$') as codici_validi,
                       count(prima_consegna_il) as consegnati,
                       count(*) filter (where prima_consegna_il = timestamptz '2026-12-01 10:00Z') as alla_data,
                       count(primo_clic_il) as clic
                  from comunicazioni_avvisi_email where comunicazione_id = ?
                """, comunicazione);
        assertThat(avvisi).containsEntry("tutti", 12L).containsEntry("codici", 12L)
                .containsEntry("codici_validi", 12L).containsEntry("consegnati", 10L)
                .containsEntry("alla_data", 10L).containsEntry("clic", 0L);
        assertThat(jdbc.queryForObject("select count(*) from comunicazioni_destinatari where comunicazione_id = ?"
                + " and confermata_il is not null", Long.class, comunicazione)).isEqualTo(3L);
        assertThat(jdbc.queryForList("select distinct tipo from utenze_consensi", String.class))
                .containsExactly("TERMINI");
        assertThat(jdbc.queryForObject("select count(*) from utenze_consensi", Long.class)).isEqualTo(12L);
    }

    private static UUID account(JdbcTemplate jdbc, String ruolo) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, 'accesso-non-previsto-nei-test', 'Account sintetico', ?, 'ATTIVO')
                """, id, id + "@picus.test", ruolo);
        return id;
    }
}
