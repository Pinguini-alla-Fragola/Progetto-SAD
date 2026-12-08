package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.utenze.api.SedeOptNonValidaException;

@DisplayName("Indirizzo della sede di un'OPT")
class IndirizzoSedeTest {

    @Test
    @DisplayName("Spazi superflui e a capo diventano un solo spazio")
    void normalizzaSpazi() {
        assertThat(IndirizzoSede.normalizza("  Via  San Giacomo\n 12/B ")).isEqualTo("Via San Giacomo 12/B");
    }

    @ParameterizedTest(name = "\"{0}\" è ammesso")
    @ValueSource(strings = {"Corso Vittorio Emanuele 1", "P.zza Dante, 3", "Via dell'Epomeo 45", "Via Mont’Oliveto 7",
            "Largo Sant'Anna 2 (scala A)", "Via IV Novembre 10-12", "Viale Unità d’Italia 8"})
    void ammessi(String indirizzo) {
        assertThat(IndirizzoSede.normalizza(indirizzo)).isNotBlank();
    }

    @ParameterizedTest(name = "\"{0}\" è rifiutato")
    @ValueSource(strings = {"", "   ", "Via", "Via Roma", "Via <b>Roma</b> 1", "Via Roma 1; drop", "Via Roma 1\u0000"})
    void rifiutati(String indirizzo) {
        assertThatThrownBy(() -> IndirizzoSede.normalizza(indirizzo)).isInstanceOf(SedeOptNonValidaException.class)
                .satisfies(e -> assertThat(((SedeOptNonValidaException) e).campo()).isEqualTo(IndirizzoSede.CAMPO));
    }

    @Test
    @DisplayName("Oltre 160 caratteri l'indirizzo è troppo lungo")
    void troppoLungo() {
        assertThatThrownBy(() -> IndirizzoSede.normalizza("Via " + "a".repeat(160) + " 1"))
                .hasMessageContaining("160");
    }

    @Test
    @DisplayName("Il testo da cercare si ripulisce come l'indirizzo, anche senza civico")
    void testoDiRicerca() {
        assertThat(IndirizzoSede.testoDiRicerca("  via\n Tol ")).contains("via Tol");
        assertThat(IndirizzoSede.testoDiRicerca("Via Toledo")).contains("Via Toledo");
    }

    @ParameterizedTest(name = "\"{0}\" non si cerca")
    @ValueSource(strings = {"", "vi", "  v  ", "Via <b>", "Via Roma; drop"})
    void testoDiRicercaNonAmmesso(String testo) {
        assertThat(IndirizzoSede.testoDiRicerca(testo)).isEmpty();
        assertThat(IndirizzoSede.testoDiRicerca(null)).isEmpty();
        assertThat(IndirizzoSede.testoDiRicerca("Via " + "a".repeat(160))).isEmpty();
    }
}
