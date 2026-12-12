package it.unina.picus.utenze.interno.persistenza;

import org.junit.jupiter.api.Tag;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.PostgresqlCondiviso;

/**
 * V67 su un database già in uso: la colonna tema di V53, che conteneva l'aspetto, diventa aspetto senza perdere le
 * scelte degli account (DISPOSITIVO diventa AUTOMATICO) e la nuova colonna tema parte da Pinguini alla Fragola.
 */
@Tag("integrazione")
@DisplayName("Migrazione V67 di tema e aspetto su database PostgreSQL esistente")
class MigrazioneTemaEAspettoTest {

    @Test
    @DisplayName("da V66 ogni account tiene il suo aspetto e riceve il tema Pinguini alla Fragola")
    void sceltePreservate() {
        var database = PostgresqlCondiviso.databaseAllaVersione("66");
        JdbcTemplate jdbc = database.jdbc();
        var dati = new DatiSintetici(jdbc);
        UUID chiaro = dati.banco("Banco chiaro");
        UUID scuro = dati.opt("OPT scura", "napoli");
        UUID dispositivo = dati.banco("Banco come il dispositivo");
        jdbc.update("update utenze_account set tema = 'SCURO' where id = ?", scuro);
        jdbc.update("update utenze_account set tema = 'DISPOSITIVO' where id = ?", dispositivo);

        assertThat(database.flyway(null).migrate().success).isTrue();

        assertThat(scelta(jdbc, chiaro)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
        assertThat(scelta(jdbc, scuro)).containsExactly("PINGUINI_ALLA_FRAGOLA", "SCURO");
        assertThat(scelta(jdbc, dispositivo)).containsExactly("PINGUINI_ALLA_FRAGOLA", "AUTOMATICO");
    }

    @Test
    @DisplayName("un account nuovo parte da Pinguini alla Fragola chiaro e i vincoli controllano la forma dei codici")
    void predefinitiEVincoli() {
        var database = PostgresqlCondiviso.databaseMigrato("migrazione_tema_e_aspetto");
        JdbcTemplate jdbc = database.jdbc();
        UUID account = new DatiSintetici(jdbc).banco("Banco nuovo");

        assertThat(scelta(jdbc, account)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
        assertThat(jdbc.queryForList("""
                select conname from pg_constraint
                where conrelid = 'utenze_account'::regclass
                  and conname in ('ck_utenze_account_tema', 'ck_utenze_account_aspetto')
                order by conname
                """, String.class)).containsExactly("ck_utenze_account_aspetto", "ck_utenze_account_tema");
        jdbc.update("update utenze_account set tema = 'BANCO_ALIMENTARE', aspetto = 'AUTOMATICO' where id = ?",
                account);
        assertThat(scelta(jdbc, account)).containsExactly("BANCO_ALIMENTARE", "AUTOMATICO");
        assertThatThrownBy(() -> jdbc.update("update utenze_account set tema = 'banco' where id = ?", account))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update utenze_account set aspetto = 'scuro' where id = ?", account))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static List<String> scelta(JdbcTemplate jdbc, UUID account) {
        return jdbc.queryForObject("select tema, aspetto from utenze_account where id = ?",
                (riga, n) -> List.of(riga.getString("tema"), riga.getString("aspetto")), account);
    }
}
