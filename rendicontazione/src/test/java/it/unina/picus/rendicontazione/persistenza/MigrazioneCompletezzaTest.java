package it.unina.picus.rendicontazione.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.rendicontazione.comune.PostgresqlDiProva;

/**
 * V2 si applica sopra V1 su un database con schede già presenti e aggiunge completezza e fotografia della replica con
 * i loro vincoli.
 */
@Tag("integrazione")
@DisplayName("Migrazione V2: completezza dei trimestri e fotografia dei compilatori")
class MigrazioneCompletezzaTest {

    @Test
    @DisplayName("Da V1 a V2 le schede restano e i nuovi vincoli rifiutano dati incoerenti")
    void daV1aV2() {
        var database = PostgresqlDiProva.databaseVuoto("v1");
        assertThat(database.flyway("1").migrate().success).isTrue();
        JdbcTemplate jdbc = database.jdbc();
        jdbc.update("""
                insert into schede (id, autore_id, tipo, anno, trimestre, inviata_il,
                    nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne, uomini, eta_minori,
                    eta_18_29, eta_30_64, eta_da_65, disabilita, paesi_terzi, stranieri_minoranze, senza_dimora)
                values (gen_random_uuid(), gen_random_uuid(), 'OPT', 2026, 2, now(), 4, 2, 1, 3, 2, 1, 1, 2, 1, 1, 0,
                    1, 0)
                """);

        assertThat(database.flyway(null).migrate().success).isTrue();

        assertThat(jdbc.queryForObject("select count(*) from schede", Integer.class)).isEqualTo(1);
        jdbc.update("insert into completezza_trimestri (anno, trimestre, stato) values (2026, 2, 'INCOMPLETO')");
        assertThat(jdbc.queryForMap("select attesi, ricevuti, progressivo, verificato_il from completezza_trimestri"))
                .containsEntry("attesi", 0).containsEntry("ricevuti", 0).containsEntry("progressivo", 0)
                .containsEntry("verificato_il", null);
        for (String errata : new String[] {
            "insert into completezza_trimestri (anno, trimestre, stato) values (2026, 3, 'SCONOSCIUTO')",
            "insert into completezza_trimestri (anno, trimestre, stato) values (2026, 5, 'COMPLETO')",
            "insert into completezza_trimestri (anno, trimestre, stato, attesi, ricevuti) values (2026, 3, 'COMPLETO', 1, 2)",
            "insert into completezza_trimestri (anno, trimestre, stato) values (2026, 2, 'COMPLETO')",
            "insert into fotografia_compilatori (id, sequenza, caricata_il) values (2, 1, now())"}) {
            assertThatThrownBy(() -> jdbc.update(errata)).as(errata)
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }
}
