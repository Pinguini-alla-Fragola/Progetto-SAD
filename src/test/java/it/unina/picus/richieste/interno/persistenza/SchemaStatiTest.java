package it.unina.picus.richieste.interno.persistenza;


import static org.assertj.core.api.Assertions.assertThat;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.StatiPratica;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * STATE-006: gli stati della pratica e gli esiti del contatto coincidono con i vincoli {@code check} dello
 * schema creato da Flyway.
 */
@IntegrazionePostgresql
@DisplayName("STATE-006 · Stati e vincoli dello schema")
class SchemaStatiTest {

    private static final Pattern VALORE = Pattern.compile("'([A-Z_]+)'");

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("gli stati della pratica coincidono con il vincolo della colonna stato")
    void statiDellaPratica() {
        assertThat(valoriAmmessi("richieste", "stato")).isEqualTo(nomi(StatoRichiesta.values()));
    }

    @Test
    @DisplayName("gli esiti del contatto coincidono con il vincolo della colonna esito")
    void esitiDelContatto() {
        assertThat(valoriAmmessi("richieste_contatti_disponibilita", "esito")).isEqualTo(nomi(EsitoContatto.values()));
    }

    @Test
    @DisplayName("i passaggi ammessi nello storico coincidono con i successori di ogni stato")
    void archiDelloStorico() {
        Set<String> archi = new TreeSet<>();
        for (StatoRichiesta da : StatoRichiesta.values()) {
            StatiPratica.di(da).successori().forEach(a -> archi.add(da + " -> " + a));
        }
        String definizione = jdbc.queryForObject("""
                select pg_get_constraintdef(oid) from pg_constraint where conname = 'ck_richieste_transizioni_arco'
                """, String.class);

        // Il vincolo elenca le coppie: ogni valore di partenza è seguito dal suo arrivo.
        List<String> valori = VALORE.matcher(definizione).results().map(valore -> valore.group(1)).toList();
        Set<String> ammessi = new TreeSet<>();
        for (int i = 0; i + 1 < valori.size(); i += 2) {
            ammessi.add(valori.get(i) + " -> " + valori.get(i + 1));
        }
        assertThat(ammessi).isEqualTo(archi);
    }

    private static Set<String> nomi(Enum<?>[] valori) {
        return new TreeSet<>(Arrays.stream(valori).map(Enum::name).toList());
    }

    /** Valori elencati dall'unico vincolo {@code check} che riguarda solo la colonna indicata. */
    private Set<String> valoriAmmessi(String tabella, String colonna) {
        List<String> definizioni = jdbc.queryForList("""
                select pg_get_constraintdef(c.oid)
                from pg_constraint c
                join pg_class t on t.oid = c.conrelid
                join pg_attribute a on a.attrelid = t.oid and a.attnum = c.conkey[1]
                where c.contype = 'c' and cardinality(c.conkey) = 1 and t.relname = ? and a.attname = ?
                """, String.class, tabella, colonna);
        assertThat(definizioni).as("un solo vincolo check su " + tabella + "." + colonna).hasSize(1);
        Set<String> valori = new TreeSet<>();
        Matcher valore = VALORE.matcher(definizioni.get(0));
        while (valore.find()) {
            valori.add(valore.group(1));
        }
        return valori;
    }
}
