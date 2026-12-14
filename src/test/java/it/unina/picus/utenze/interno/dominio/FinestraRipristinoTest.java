package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.Period;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("unit")
@DisplayName("Finestra di ripristino dopo la revoca")
class FinestraRipristinoTest {

    private static final FinestraRipristino CINQUE_ANNI = new FinestraRipristino(Period.ofYears(5));
    private static final Instant ORA = Instant.parse("2026-12-07T10:00:00Z");

    @Test
    @DisplayName("I dati sono conservati fino alla scadenza esclusa: revoca più il periodo")
    void confineDellaScadenza() {
        Instant revoca = Instant.parse("2021-12-07T10:00:00Z");

        assertThat(CINQUE_ANNI.scadenza(revoca)).isEqualTo(ORA);
        assertThat(CINQUE_ANNI.datiConservati(revoca, ORA.minusSeconds(1))).as("un secondo prima")
                .isTrue();
        assertThat(CINQUE_ANNI.datiConservati(revoca, ORA)).as("alla scadenza esatta").isFalse();
        assertThat(CINQUE_ANNI.datiConservati(revoca, ORA.plusSeconds(1))).as("dopo la scadenza").isFalse();
    }

    @Test
    @DisplayName("Una revoca del 29 febbraio scade il 28 febbraio, "
            + "con lo stesso esito per scheda, riattivazione e ricerca")
    void revocaDelVentinoveFebbraio() {
        Instant revoca = Instant.parse("2024-02-29T12:00:00Z");
        Instant scadenza = Instant.parse("2029-02-28T12:00:00Z");

        assertThat(CINQUE_ANNI.scadenza(revoca)).isEqualTo(scadenza);
        assertThat(CINQUE_ANNI.datiConservati(revoca, scadenza.minusSeconds(1))).as("un secondo prima")
                .isTrue();
        assertThat(CINQUE_ANNI.datiConservati(revoca, scadenza)).as("alla scadenza esatta").isFalse();
        assertThat(CINQUE_ANNI.datiConservati(revoca, Instant.parse("2029-02-28T12:01:00Z")))
                .as("dopo la scadenza").isFalse();
    }

    @Test
    @DisplayName("Un account senza data di revoca non è revocato: i suoi dati restano conservati")
    void senzaDataDiRevoca() {
        assertThat(CINQUE_ANNI.datiConservati(null, ORA)).isTrue();
    }

    @ParameterizedTest(name = "periodo di {0} giorni")
    @ValueSource(ints = {0, -1})
    @DisplayName("Un periodo nullo o negativo non è ammesso")
    void periodoNonPositivo(int giorni) {
        Period periodo = Period.ofDays(giorni);

        assertThatThrownBy(() -> new FinestraRipristino(periodo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Un periodo assente non è ammesso")
    void periodoAssente() {
        assertThatThrownBy(() -> new FinestraRipristino(null)).isInstanceOf(NullPointerException.class);
    }
}
