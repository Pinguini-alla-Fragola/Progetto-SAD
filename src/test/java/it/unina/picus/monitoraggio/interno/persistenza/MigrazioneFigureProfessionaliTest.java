package it.unina.picus.monitoraggio.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.monitoraggio.interno.dominio.FigureDiProva;
import it.unina.picus.shared.PostgresqlCondiviso;

/**
 * Un database con schede che dichiarano una delle tre tipologie fisse passa alle figure professionali del Banco: ogni
 * scheda di un operatore dichiara la sua figura con tutte le ore del trimestre, le OPT nessuna, e la colonna della
 * tipologia sparisce.
 */
@Tag("integrazione")
@DisplayName("Migrazione delle tipologie fisse alle figure professionali su database PostgreSQL esistente")
class MigrazioneFigureProfessionaliTest {

    /** Ultima versione con la tipologia dell'operatore sulla scheda. */
    private static final String TIPOLOGIE_FISSE = "87";

    @Test
    @DisplayName("Ogni scheda di un operatore dichiara la figura della sua tipologia con le ore del trimestre")
    void tipologieDiventanoFigure() {
        var database = PostgresqlCondiviso.databaseAllaVersione(TIPOLOGIE_FISSE);
        JdbcTemplate jdbc = database.jdbc();
        UUID psicologo = schedaOperatore(jdbc, "PSICOLOGO", "36.50");
        UUID mediatore = schedaOperatore(jdbc, "MEDIATORE_SOCIO_CULTURALE", "0");
        UUID opt = UUID.randomUUID();
        jdbc.update("""
                insert into monitoraggio_schede (id, autore_id, tipo, anno, trimestre, inviata_il,
                    nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne, uomini, eta_minori,
                    eta_18_29, eta_30_64, eta_da_65, disabilita, paesi_terzi, stranieri_minoranze, senza_dimora)
                values (?, ?, 'OPT', 2026, 3, now(), 4, 2, 1, 3, 2, 1, 1, 2, 1, 1, 0, 1, 0)
                """, opt, account(jdbc, "OPT"));

        assertThat(database.flyway(null).migrate().success).isTrue();

        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_name = 'monitoraggio_schede' and column_name = 'tipologia_operatore'
                """, Long.class)).isZero();
        List<Map<String, Object>> figure = jdbc.queryForList(
                "select scheda_id, figura_id, ore from monitoraggio_schede_figure order by ore desc");
        assertThat(figure).hasSize(2);
        assertThat(figure.get(0)).containsEntry("scheda_id", psicologo)
                .containsEntry("figura_id", FigureDiProva.PSICOLOGO)
                .containsEntry("ore", new BigDecimal("36.50"));
        assertThat(figure.get(1)).containsEntry("scheda_id", mediatore)
                .containsEntry("figura_id", FigureDiProva.MEDIATORE);
        assertThat(jdbc.queryForList("select nome from monitoraggio_figure where attiva order by posizione",
                String.class)).containsExactly("Assistente sociale", "Psicologo", "Mediatore socio culturale");
        assertThat(jdbc.queryForObject("select versione_record from monitoraggio_elenco_figure", Long.class)).isZero();
    }

    private static UUID schedaOperatore(JdbcTemplate jdbc, String tipologia, String ore) {
        UUID scheda = UUID.randomUUID();
        UUID autore = account(jdbc, "OPERATORE");
        jdbc.update("""
                insert into monitoraggio_schede (id, autore_id, tipo, anno, trimestre, inviata_il, nome, cognome,
                    codice_fiscale, luogo_nascita, data_nascita, tipologia_operatore, tipologia_contratto, livello,
                    costo_orario, ore, nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne,
                    uomini, eta_minori, eta_18_29, eta_30_64, eta_da_65, disabilita, paesi_terzi,
                    stranieri_minoranze, senza_dimora)
                values (?, ?, 'OPERATORE', 2026, 3, now(), 'Anna', 'Russo', 'RSSNNA90A41F839X', 'Napoli',
                    date '1990-01-01', ?, 'CO_CO_CO', null, 20, ?::numeric, 4, 2, 1, 3, 2, 1, 1, 2, 1, 1, 0, 1, 0)
                """, scheda, autore, tipologia, ore);
        return scheda;
    }

    private static UUID account(JdbcTemplate jdbc, String ruolo) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, 'accesso-non-previsto-nei-test', ?, ?, 'ATTIVO')
                """, id, id + "@picus.test", ruolo + " sintetico", ruolo);
        return id;
    }
}
