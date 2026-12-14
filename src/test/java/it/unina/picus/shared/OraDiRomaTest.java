package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.format.DateTimeParseException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Date e ore scritte nell'interfaccia: senza fuso valgono come ora di Roma, con un fuso si leggono come sono. */
@Tag("unit")
@DisplayName("Ora di Roma")
class OraDiRomaTest {

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
        "2026-03-14T10:30, 2026-03-14T09:30:00Z",
        "2026-07-01T10:30, 2026-07-01T08:30:00Z",
        "2026-07-01T10:30:45, 2026-07-01T08:30:45Z",
        "2026-12-31T23:59, 2026-12-31T22:59:00Z",
        "2026-03-29T03:00, 2026-03-29T01:00:00Z"
    })
    @DisplayName("Senza fuso la data e l'ora sono quelle di Roma, con l'ora solare o legale del giorno")
    void senzaFuso(String testo, String atteso) {
        assertThat(OraDiRoma.leggi(testo)).isEqualTo(Instant.parse(atteso));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"2026-03-14T09:30:00Z", "2026-03-14T10:30:00+01:00", "2026-03-14T04:30:00-05:00"})
    @DisplayName("Con un fuso o con Z l'istante resta quello indicato")
    void conFuso(String testo) {
        assertThat(OraDiRoma.leggi(testo)).isEqualTo(Instant.parse("2026-03-14T09:30:00Z"));
    }

    @Test
    @DisplayName("Gli spazi intorno al valore non contano")
    void spaziIgnorati() {
        assertThat(OraDiRoma.leggi("  2026-03-14T10:30 \n")).isEqualTo(Instant.parse("2026-03-14T09:30:00Z"));
    }

    @Test
    @DisplayName("Un orario saltato dal passaggio all'ora legale non esiste a Roma ed è rifiutato")
    void orarioSaltato() {
        assertThatThrownBy(() -> OraDiRoma.leggi("2026-03-29T02:30")).isInstanceOf(DateTimeParseException.class);
    }

    @Test
    @DisplayName("Un orario ripetuto al ritorno dell'ora solare si legge con l'ora legale, la prima delle due")
    void orarioRipetuto() {
        assertThat(OraDiRoma.leggi("2026-10-25T02:30")).isEqualTo(Instant.parse("2026-10-25T00:30:00Z"));
    }

    @ParameterizedTest(name = "«{0}»")
    @ValueSource(strings = {"", "domani", "2026-03-14", "10:30", "2026-02-30T10:00", "2026-03-14T24:00",
        "14/03/2026 10:30"})
    @DisplayName("Testi che non sono una data esistente con orario sono rifiutati")
    void testoNonValido(String testo) {
        assertThatThrownBy(() -> OraDiRoma.leggi(testo)).isInstanceOf(DateTimeParseException.class);
    }
}
