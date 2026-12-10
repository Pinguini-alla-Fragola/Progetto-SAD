package it.unina.picus.comunicazioni.interno.persistenza;

import org.junit.jupiter.api.Tag;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.shared.PostgresqlCondiviso;

/**
 * Aggiornamento di un database con comunicazioni già inviate alla versione che registra il genere: i promemoria
 * preparati dalla pagina del Banco restano promemoria, tutto il resto resta comunicazione.
 */
@Tag("integrazione")
@DisplayName("Migrazione del genere delle comunicazioni su database PostgreSQL esistente")
class MigrazioneGenereComunicazioniTest {

    @Test
    @DisplayName("Da V31 all'ultima versione lo storico conserva gli elenchi in cui compariva")
    void storicoClassificatoComePrima() {
        var database = PostgresqlCondiviso.databaseAllaVersione("31");
        JdbcTemplate jdbc = database.jdbc();
        UUID banco = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, 'accesso-non-previsto-nei-test', 'Banco sintetico', 'BANCO', 'ATTIVO')
                """, banco, banco + "@picus.test");
        UUID schede = comunicazione(jdbc, banco, "Promemoria scheda trimestrale – 3º trimestre 2026");
        UUID conteggi = comunicazione(jdbc, banco, "Promemoria conteggi trimestrali – 3º trimestre 2026");
        UUID libera = comunicazione(jdbc, banco, "Riunione di coordinamento");
        UUID senzaOggetto = comunicazione(jdbc, banco, null);

        assertThat(database.flyway(null).migrate().success).isTrue();

        assertThat(genere(jdbc, schede)).isEqualTo("PROMEMORIA");
        assertThat(genere(jdbc, conteggi)).isEqualTo("PROMEMORIA");
        assertThat(genere(jdbc, libera)).isEqualTo("COMUNICAZIONE");
        assertThat(genere(jdbc, senzaOggetto)).isEqualTo("COMUNICAZIONE");
        assertThatThrownBy(() -> comunicazione(jdbc, banco, "Senza genere"))
                .as("dopo la migrazione il genere è obbligatorio")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static UUID comunicazione(JdbcTemplate jdbc, UUID mittente, String titolo) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into comunicazioni (id, mittente_id, titolo, testo, tipo_destinatari, inviata_il)
                values (?, ?, ?, 'Testo sintetico', 'TUTTE_LE_OPT', ?)
                """, id, mittente, titolo, Timestamp.from(Instant.parse("2026-10-01T09:00:00Z")));
        return id;
    }

    private static String genere(JdbcTemplate jdbc, UUID id) {
        return jdbc.queryForObject("select genere from comunicazioni where id = ?", String.class, id);
    }
}
