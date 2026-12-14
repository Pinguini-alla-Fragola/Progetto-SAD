package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("unit")
@DisplayName("Indirizzo della sede di un'OPT")
class IndirizzoSedeTest {

    private static final int LUNGHEZZA_MASSIMA = 160;

    @Test
    @DisplayName("Spazi superflui e a capo diventano un solo spazio")
    void normalizzaSpazi() {
        assertThat(IndirizzoSede.normalizza("  Via  San Giacomo\n 12/B ")).isEqualTo("Via San Giacomo 12/B");
    }

    @ParameterizedTest(name = "\"{0}\" è ammesso")
    @ValueSource(strings = {"Corso Vittorio Emanuele 1", "P.zza Dante, 3", "Via dell'Epomeo 45", "Via Mont’Oliveto 7",
            "Largo Sant'Anna 2 (scala A)", "Via IV Novembre 10-12", "Viale Unità d’Italia 8"})
    void ammessi(String indirizzo) {
        assertThat(IndirizzoSede.normalizza(indirizzo)).isEqualTo(indirizzo);
    }

    @ParameterizedTest(name = "\"{0}\" è rifiutato")
    @ValueSource(strings = {"", "   ", "Via", "Via Roma", "Via <b>Roma</b> 1", "Via Roma 1; drop", "Via Roma 1\u0000"})
    void rifiutati(String indirizzo) {
        assertThatThrownBy(() -> IndirizzoSede.normalizza(indirizzo))
                .isInstanceOfSatisfying(SedeOptNonValidaException.class,
                        e -> assertThat(e.campo()).isEqualTo(IndirizzoSede.CAMPO));
    }

    @Test
    @DisplayName("Oltre 160 caratteri l'indirizzo è troppo lungo")
    void troppoLungo() {
        assertThatThrownBy(() -> IndirizzoSede.normalizza("Via " + "a".repeat(LUNGHEZZA_MASSIMA) + " 1"))
                .hasMessageContaining("160");
    }

    @ParameterizedTest(name = "«{0}» si cerca come «{1}»")
    @CsvSource(ignoreLeadingAndTrailingWhitespace = false, value = {"'  via\n Tol ',via Tol", "Via Toledo,Via Toledo"})
    @DisplayName("Il testo da cercare si ripulisce come l'indirizzo, anche senza civico")
    void testoDiRicerca(String testo, String ripulito) {
        assertThat(IndirizzoSede.testoDiRicerca(testo)).contains(ripulito);
    }

    @ParameterizedTest(name = "«{0}» non si cerca")
    @NullSource
    @ValueSource(strings = {"", "vi", "  v  ", "Via <b>", "Via Roma; drop"})
    @DisplayName("Un testo assente, troppo corto o con caratteri non ammessi non si cerca")
    void testoDiRicercaNonAmmesso(String testo) {
        assertThat(IndirizzoSede.testoDiRicerca(testo)).isEmpty();
    }

    @Test
    @DisplayName("Oltre 160 caratteri il testo non si cerca")
    void testoDiRicercaTroppoLungo() {
        assertThat(IndirizzoSede.testoDiRicerca("Via " + "a".repeat(LUNGHEZZA_MASSIMA))).isEmpty();
    }
}
