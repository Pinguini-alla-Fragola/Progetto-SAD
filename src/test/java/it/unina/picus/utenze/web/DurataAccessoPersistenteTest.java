package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@Tag("unit")
class DurataAccessoPersistenteTest {

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
        "P30D, 30 giorni",
        "P1D, 1 giorno",
        "PT36H, 36 ore",
        "PT1H30M, 1 ora e 30 minuti",
        "PT1M1S, 1 minuto e 1 secondo",
        "PT2H15M3S, '2 ore, 15 minuti e 3 secondi'",
        "PT1.5S, 1 secondo",
        "PT0.5S, meno di un secondo"
    })
    @DisplayName("La durata del cookie si legge in italiano senza arrotondare a giorni interi")
    void durataInItaliano(Duration durata, String testo) {
        assertThat(DurataAccessoPersistente.inItaliano(durata)).isEqualTo(testo);
    }
}
