package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Guardie di {@link DatiSintetici#svuota()} sul database appena migrato, senza Spring: l'elenco scritto a mano delle
 * tabelle di riferimento deve restare quello delle tabelle che le migrazioni riempiono, e lo svuotamento deve
 * lasciarle con i valori delle migrazioni (più il comune lontano delle fixture). La prossima migrazione con dati iniziali fa fallire qui il test, con il
 * nome della tabella, invece di un test lontano che trova la tabella vuota.
 */
@Tag("integrazione")
@DisplayName("Svuotamento del database di prova: tabelle di riferimento")
class DatiSinteticiTest {

    @Test
    @DisplayName("Le tabelle di riferimento sono esattamente quelle che le migrazioni riempiono")
    void tabelleDiRiferimentoComeLeMigrazioni() {
        JdbcTemplate jdbc = PostgresqlCondiviso.databaseMigrato("guardia_riferimento").jdbc();

        assertThat(tabelleConRighe(jdbc))
                .as("tabelle con righe dopo le migrazioni: aggiornare DatiSintetici.TABELLE_DI_RIFERIMENTO")
                .containsExactlyInAnyOrderElementsOf(DatiSintetici.TABELLE_DI_RIFERIMENTO);
    }

    @Test
    @DisplayName("Dopo lo svuotamento le tabelle di riferimento hanno i valori delle migrazioni e le altre sono vuote")
    void svuotaTornaAlleMigrazioni() {
        JdbcTemplate modello = PostgresqlCondiviso.databaseMigrato("guardia_modello").jdbc();
        // L'unica riga che svuota() aggiunge apposta ai dati di riferimento: il comune lontano delle fixture.
        modello.update("insert into catalogo_comuni (codice, nome) values (?, 'Comune lontano')",
                DatiSintetici.COMUNE_LONTANO);
        JdbcTemplate jdbc = PostgresqlCondiviso.databaseMigrato("guardia_svuota").jdbc();
        // Cambia le colonne che l'applicazione modifica nelle tabelle di riferimento.
        jdbc.batchUpdate(
                "update catalogo_misure set attiva = not attiva, erogabile_a_distanza = not erogabile_a_distanza",
                "update monitoraggio_finestre_rettifica set correzioni_abilitate = true,"
                        + " scadenza_correzioni = now(), versione_record = versione_record + 1",
                "update richieste_impostazioni_privacy set oscuramento_attivo = not oscuramento_attivo,"
                        + " versione_record = versione_record + 1, aggiornata_il = now()",
                "update comunicazioni_impostazione_lettura set conferma_all_apertura = not conferma_all_apertura,"
                        + " versione_record = versione_record + 1, aggiornata_il = now()",
                "update monitoraggio_figure set nome = nome || ' rinominata', attiva = false,"
                        + " posizione = 4 - posizione",
                "insert into monitoraggio_figure (id, nome, posizione, attiva)"
                        + " values (gen_random_uuid(), 'Educatore professionale', 4, true)",
                "update monitoraggio_elenco_figure set versione_record = versione_record + 3");

        new DatiSintetici(jdbc).svuota();

        assertThat(impronte(jdbc)).isEqualTo(impronte(modello));
        assertThat(tabelleConRighe(jdbc)).containsExactlyInAnyOrderElementsOf(DatiSintetici.TABELLE_DI_RIFERIMENTO);
    }

    /** Le tabelle dello schema con almeno una riga, tranne la storia di Flyway. */
    private static List<String> tabelleConRighe(JdbcTemplate jdbc) {
        return tabelle(jdbc).stream()
                .filter(tabella -> Boolean.TRUE.equals(
                        jdbc.queryForObject("select exists (select 1 from " + tabella + ")", Boolean.class)))
                .toList();
    }

    private static List<String> tabelle(JdbcTemplate jdbc) {
        return jdbc.queryForList("""
                select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace
                where n.nspname = current_schema() and c.relkind in ('r', 'p') and c.relname <> 'flyway_schema_history'
                order by c.relname
                """, String.class);
    }

    /** Impronta del contenuto di ogni tabella di riferimento, indipendente dall'ordine fisico delle righe. */
    private static Map<String, String> impronte(JdbcTemplate jdbc) {
        Map<String, String> impronte = new TreeMap<>();
        for (String tabella : DatiSintetici.TABELLE_DI_RIFERIMENTO) {
            impronte.put(tabella, jdbc.queryForObject("select md5(coalesce(string_agg(t::text, '|' order by t::text),"
                    + " '')) from " + tabella + " t", String.class));
        }
        return impronte;
    }
}
