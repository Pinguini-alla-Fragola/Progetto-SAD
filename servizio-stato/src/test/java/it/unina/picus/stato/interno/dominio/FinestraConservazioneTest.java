package it.unina.picus.stato.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** DUP-115: una sola finestra di 90 giorni civili italiani per barre, disservizi, incidenti e manutenzioni. */
@DisplayName("Finestra di conservazione di 90 giorni civili italiani")
class FinestraConservazioneTest {

    @Test
    @DisplayName("La finestra comprende oggi e gli 89 giorni precedenti")
    void novantaGiorniConOggi() {
        assertThat(FinestraConservazione.primoGiorno(LocalDate.of(2026, 12, 10))).isEqualTo(LocalDate.of(2026, 9, 12));
    }

    @Test
    @DisplayName("L'inizio è la mezzanotte italiana del primo giorno, anche se in mezzo c'è il cambio dell'ora")
    void inizioAllaMezzanotteItaliana() {
        // 10 dicembre (ora solare) → primo giorno 12 settembre, ancora in ora legale: mezzanotte = 22:00 UTC dell'11.
        assertThat(FinestraConservazione.inizio(Instant.parse("2026-12-10T10:00:00Z")))
                .isEqualTo(Instant.parse("2026-09-11T22:00:00Z"));
    }

    @Test
    @DisplayName("Il giorno di un istante è quello italiano: le 23:30 UTC del 9 sono già il 10 a Roma")
    void giornoItaliano() {
        assertThat(FinestraConservazione.giorno(Instant.parse("2026-12-09T23:30:00Z")))
                .isEqualTo(LocalDate.of(2026, 12, 10));
    }

    @Test
    @DisplayName("Un elemento concluso all'inizio della finestra si conserva, un istante prima no")
    void bordoDellaFinestra() {
        Instant ora = Instant.parse("2026-12-10T10:00:00Z");
        Instant inizio = FinestraConservazione.inizio(ora);
        assertThat(FinestraConservazione.conserva(inizio, ora)).isTrue();
        assertThat(FinestraConservazione.conserva(inizio.minusMillis(1), ora)).isFalse();
    }
}
