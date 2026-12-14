package it.unina.picus.comunicazioni.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.shared.PostgresqlCondiviso;

/**
 * Aggiornamento di un database con comunicazioni già inviate alla versione che registra il formato del testo: tutto ciò
 * che c'era prima della barra di formattazione resta testo semplice, qualunque segno contenga.
 */
@Tag("integrazione")
@DisplayName("Migrazione del formato del testo delle comunicazioni su database PostgreSQL esistente")
class MigrazioneFormatoTestoComunicazioniTest {

    @Test
    @DisplayName("Da V86 all'ultima versione comunicazioni e promemoria già inviati restano testo semplice")
    void storicoInTestoSemplice() {
        var database = PostgresqlCondiviso.databaseAllaVersione("86");
        JdbcTemplate jdbc = database.jdbc();
        UUID banco = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, 'accesso-non-previsto-nei-test', 'Banco sintetico', 'BANCO', 'ATTIVO')
                """, banco, banco + "@picus.test");
        UUID comunicazione = comunicazione(jdbc, banco, "COMUNICAZIONE", "1. Napoli\n3. Portici\n\n[Turno]: 15:00");
        UUID promemoria = comunicazione(jdbc, banco, "PROMEMORIA", "Compila la scheda entro venerdì");

        assertThat(database.flyway(null).migrate().success).isTrue();

        assertThat(formato(jdbc, comunicazione)).isEqualTo("TESTO");
        assertThat(formato(jdbc, promemoria)).isEqualTo("TESTO");
        UUID nuova = UUID.randomUUID();
        assertThatThrownBy(() -> jdbc.update("""
                insert into comunicazioni (id, mittente_id, testo, tipo_destinatari, inviata_il, genere, formato_testo)
                values (?, ?, 'Testo', 'TUTTE_LE_OPT', now(), 'COMUNICAZIONE', 'HTML')
                """, nuova, banco))
                .as("il formato è solo testo semplice o Markdown")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static UUID comunicazione(JdbcTemplate jdbc, UUID mittente, String genere, String testo) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into comunicazioni (id, mittente_id, titolo, testo, tipo_destinatari, inviata_il, genere)
                values (?, ?, 'Oggetto', ?, 'TUTTE_LE_OPT', ?, ?)
                """, id, mittente, testo, Timestamp.from(Instant.parse("2026-10-01T09:00:00Z")), genere);
        return id;
    }

    private static String formato(JdbcTemplate jdbc, UUID id) {
        return jdbc.queryForObject("select formato_testo from comunicazioni where id = ?", String.class, id);
    }
}
