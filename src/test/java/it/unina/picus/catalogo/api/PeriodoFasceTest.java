package it.unina.picus.catalogo.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.catalogo.api.FasceOpt.Periodo;

@DisplayName("Periodo di consultazione delle fasce (#325)")
@Tag("unit")
class PeriodoFasceTest {

    private static final LocalDate OGGI = LocalDate.of(2026, 12, 5);

    @Test
    @DisplayName("Senza estremi parte da oggi per quattro settimane")
    void predefinito() {
        assertThat(Periodo.conPredefiniti(null, null, OGGI)).isEqualTo(new Periodo(OGGI, OGGI.plusDays(27)));
        assertThat(Periodo.conPredefiniti(OGGI.plusDays(3), null, OGGI).al()).isEqualTo(OGGI.plusDays(30));
        assertThat(new Periodo(OGGI, OGGI).giorni()).containsExactly(OGGI);
    }

    @Test
    @DisplayName("Al massimo 92 giorni, ultimo giorno non precedente al primo, anni da 1 a 9999")
    void limiti() {
        assertThat(new Periodo(OGGI, OGGI.plusDays(91)).giorni()).hasSize(92);
        assertThatThrownBy(() -> new Periodo(OGGI, OGGI.plusDays(92)))
                .isInstanceOfSatisfying(PeriodoNonValidoException.class,
                        ex -> assertThat(ex.campi()).containsEntry("al", "Consulta al massimo 92 giorni alla volta"));
        assertThatThrownBy(() -> new Periodo(OGGI, OGGI.minusDays(1)))
                .isInstanceOfSatisfying(PeriodoNonValidoException.class,
                        ex -> assertThat(ex.campi()).containsOnlyKeys("al"));
        assertThatThrownBy(() -> Periodo.conPredefiniti(LocalDate.of(10_000, 1, 1), null, OGGI))
                .isInstanceOfSatisfying(PeriodoNonValidoException.class,
                        ex -> assertThat(ex.campi()).containsOnlyKeys("dal"));
        assertThatThrownBy(() -> Periodo.conPredefiniti(LocalDate.MAX, null, OGGI))
                .isInstanceOf(PeriodoNonValidoException.class);
    }
}
