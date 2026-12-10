package it.unina.picus.registro.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Test di unità della #376 sul periodo di conservazione delle voci (story #373, criterio 7).
 *
 * Valori limite sul numero di mesi (da 1 a 120) e calcolo del limite in ora di Roma: stesso giorno e stessa ora
 * locale, anche quando tra le due date cambia l'ora legale o il mese di arrivo è più corto.
 */
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Periodo di conservazione del registro")
class PeriodoDiConservazioneTest {

    @ParameterizedTest(name = "{0} mesi ammessi")
    @ValueSource(ints = {1, 6, PeriodoDiConservazione.MESI_MASSIMI})
    @DisplayName("Da 1 a 120 mesi il periodo è valido")
    void mesiAmmessi(int mesi) {
        assertThat(new PeriodoDiConservazione(mesi).mesi()).isEqualTo(mesi);
    }

    @ParameterizedTest(name = "{0} mesi rifiutati")
    @ValueSource(ints = {Integer.MIN_VALUE, -1, 0, PeriodoDiConservazione.MESI_MASSIMI + 1, Integer.MAX_VALUE})
    @DisplayName("Fuori dai limiti il periodo è rifiutato: un errore di configurazione ferma l'avvio")
    void mesiRifiutati(int mesi) {
        assertThatIllegalArgumentException().isThrownBy(() -> new PeriodoDiConservazione(mesi))
                .withMessageContaining(String.valueOf(mesi));
    }

    @ParameterizedTest(name = "{0} mesi prima di {1}: {2}")
    @CsvSource({
        // stesso giorno alla stessa ora di Roma
        "6, 2026-10-15T08:00:00Z, 2026-04-15T08:00:00Z",
        // 15 novembre ore 10 a Roma (UTC+1) -> 15 maggio ore 10 a Roma (UTC+2): conta l'ora di Roma, non l'UTC
        "6, 2026-11-15T09:00:00Z, 2026-05-15T08:00:00Z",
        // 31 agosto ore 12 a Roma -> 28 febbraio ore 12 a Roma: il mese di arrivo è più corto (2026 non è bisestile)
        "6, 2026-08-31T10:00:00Z, 2026-02-28T11:00:00Z",
        // valori limite del periodo: un mese e dieci anni
        "1, 2026-12-10T11:00:00Z, 2026-11-10T11:00:00Z",
        "120, 2026-12-10T11:00:00Z, 2016-12-10T11:00:00Z"
    })
    @DisplayName("Il limite è lo stesso giorno alla stessa ora di Roma, anche tra ora legale e solare e nei mesi corti")
    void limite(int mesi, Instant ora, Instant atteso) {
        assertThat(new PeriodoDiConservazione(mesi).limite(ora)).isEqualTo(atteso);
    }
}