package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** #363 · Il trimestre rendicontato: dal client, dal calendario di Roma e come lo scrive il modello del committente. */
@Tag("unit")
@DisplayName("Trimestre di rendicontazione")
class TrimestreTest {

    @Test
    @DisplayName("Anno e trimestre validi del client diventano un trimestre; il costruttore rifiuta un trimestre fuori")
    void leggi() {
        assertThat(Trimestre.leggi(2026, 3)).isEqualTo(new Trimestre(2026, 3));
        assertThatThrownBy(() -> new Trimestre(2026, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest(name = "anno {0}, trimestre {1}: errore sui campi {2}")
    @CsvSource(delimiter = ';', value = {
            "    ; 5; anno,trimestre",
            "1999; 1; anno",
            "2101; 0; anno,trimestre"
    })
    @DisplayName("Dati del client non validi: un errore per ogni campo da correggere")
    void leggiNonValidi(Integer anno, Integer trimestre, String campi) {
        DatiSchedaNonValidiException errore = catchThrowableOfType(DatiSchedaNonValidiException.class,
                () -> Trimestre.leggi(anno, trimestre));

        assertThat(errore.campi()).containsOnlyKeys(campi.split(","));
    }

    @Test
    @DisplayName("Si rendiconta l'ultimo trimestre concluso, anche a cavallo dell'anno")
    void ultimoConcluso() {
        assertThat(Trimestre.di(LocalDate.of(2026, 9, 30))).isEqualTo(new Trimestre(2026, 3));
        assertThat(Trimestre.ultimoConcluso(LocalDate.of(2026, 10, 1))).isEqualTo(new Trimestre(2026, 3));
        assertThat(Trimestre.ultimoConcluso(LocalDate.of(2027, 1, 1))).isEqualTo(new Trimestre(2026, 4));
        assertThat(new Trimestre(2026, 1).precedente()).isEqualTo(new Trimestre(2025, 4));
    }

    @Test
    @DisplayName("Un trimestre è concluso dal primo giorno del trimestre dopo")
    void concluso() {
        Trimestre terzo = new Trimestre(2026, 3);
        assertThat(terzo.concluso(LocalDate.of(2026, 9, 30))).isFalse();
        assertThat(terzo.concluso(LocalDate.of(2026, 10, 1))).isTrue();
        assertThat(new Trimestre(2099, 1).concluso(LocalDate.of(2026, 12, 8))).isFalse();
    }

    @Test
    @DisplayName("Per la prima volta si invia solo l'ultimo trimestre concluso: non quelli prima, né quello in corso")
    void compilabile() {
        LocalDate primoOttobre = LocalDate.of(2026, 10, 1);
        assertThat(new Trimestre(2026, 3).verificaCompilabile(primoOttobre)).isEqualTo(new Trimestre(2026, 3));
        assertThat(new Trimestre(2026, 4).verificaCompilabile(LocalDate.of(2027, 1, 1)))
                .isEqualTo(new Trimestre(2026, 4));
        for (Trimestre rifiutato : List.of(new Trimestre(2026, 2), new Trimestre(2025, 4), new Trimestre(2026, 4))) {
            DatiSchedaNonValidiException errore = catchThrowableOfType(DatiSchedaNonValidiException.class,
                    () -> rifiutato.verificaCompilabile(primoOttobre));
            assertThat(errore).as(rifiutato.toString()).isNotNull();
            assertThat(errore.campi()).containsOnlyKeys("trimestre");
        }
    }

    @Test
    @DisplayName("I mesi si scrivono come nel modello e i trimestri si ordinano nel tempo")
    void mesiEOrdine() {
        assertThat(new Trimestre(2026, 3).mesiDelModello()).isEqualTo("LUGLIO - AGOSTO - SETTEMBRE 2026");
        assertThat(new Trimestre(2027, 1).mesiDelModello()).isEqualTo("GENNAIO - FEBBRAIO - MARZO 2027");
        List<Trimestre> ordinati = List.of(new Trimestre(2026, 4), new Trimestre(2025, 4), new Trimestre(2026, 1))
                .stream().sorted().toList();
        assertThat(ordinati).containsExactly(new Trimestre(2025, 4), new Trimestre(2026, 1), new Trimestre(2026, 4));
    }
}
