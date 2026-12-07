package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.Period;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
@DisplayName("Finestra di ripristino dopo la revoca")
class FinestraRipristinoTest {

    private static final FinestraRipristino CINQUE_ANNI = new FinestraRipristino(Period.ofYears(5));
    private static final Instant ORA = Instant.parse("2026-12-07T10:00:00Z");

    @Test
    @DisplayName("Revocato da meno di cinque anni: il profilo è conservato; da cinque anni o più: è scaduto")
    void confineDeiCinqueAnni() {
        Instant limite = Instant.parse("2021-12-07T10:00:00Z");

        assertThat(CINQUE_ANNI.limiteRevoche(ORA)).isEqualTo(limite);
        assertThat(CINQUE_ANNI.profiloConservato(limite.plusSeconds(1), ORA)).isTrue();
        assertThat(CINQUE_ANNI.profiloConservato(limite, ORA)).isFalse();
        assertThat(CINQUE_ANNI.profiloConservato(limite.minusSeconds(1), ORA)).isFalse();
    }

    @Test
    @DisplayName("Una revoca senza data, avvenuta prima che PICUS la registrasse, conserva il profilo")
    void revocaSenzaData() {
        assertThat(CINQUE_ANNI.profiloConservato(null, ORA)).isTrue();
    }

    @Test
    @DisplayName("La scadenza indicata al Banco è la data della revoca più il periodo, anche dal 29 febbraio")
    void scadenza() {
        assertThat(CINQUE_ANNI.scadenza(Instant.parse("2024-02-29T08:00:00Z")))
                .isEqualTo(Instant.parse("2029-02-28T08:00:00Z"));
    }

    @Test
    @DisplayName("Un periodo nullo o negativo non è ammesso")
    void periodoNonValido() {
        assertThatThrownBy(() -> new FinestraRipristino(Period.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FinestraRipristino(Period.ofDays(-1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FinestraRipristino(null)).isInstanceOf(NullPointerException.class);
    }
}
