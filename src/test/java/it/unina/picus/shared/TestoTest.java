package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.shared.Testo.Impaginazione;

/** Un solo controllo dei caratteri di controllo per i testi scritti dagli utenti, con o senza a capo e tabulazioni. */
@Tag("unit")
@DisplayName("Testi: caratteri di controllo")
class TestoTest {

    @ParameterizedTest
    @EnumSource(Impaginazione.class)
    @DisplayName("Un testo assente o normale non contiene caratteri di controllo")
    void testoNormale(Impaginazione impaginazione) {
        assertThat(Testo.contieneCaratteriDiControllo(null, impaginazione)).isFalse();
        assertThat(Testo.contieneCaratteriDiControllo("", impaginazione)).isFalse();
        assertThat(Testo.contieneCaratteriDiControllo("Via Toledo 10, Napoli – àèìòù €", impaginazione)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r", "\t"})
    @DisplayName("A capo e tabulazione sono ammessi solo dove il testo ha un'impaginazione")
    void impaginazione(String carattere) {
        String testo = "prima riga" + carattere + "seconda riga";

        assertThat(Testo.contieneCaratteriDiControllo(testo, Impaginazione.AMMESSA)).isFalse();
        assertThat(Testo.contieneCaratteriDiControllo(testo, Impaginazione.VIETATA)).isTrue();
    }

    @Test
    @DisplayName("Gli altri caratteri di controllo non sono mai ammessi")
    void altriCaratteriDiControllo() {
        assertThat(List.of('\u0000', '\u0007', '\u001B', '\u007F', '\u0085')).allSatisfy(carattere ->
                assertThat(Impaginazione.values()).as("U+%04X con qualunque impaginazione", (int) carattere)
                        .allSatisfy(impaginazione ->
                                assertThat(Testo.contieneCaratteriDiControllo("testo" + carattere, impaginazione))
                                        .isTrue()));
    }

    @ParameterizedTest
    @EnumSource(Impaginazione.class)
    @DisplayName("#207 - Un surrogato spaiato non è ammesso; una coppia completa sì")
    void surrogati(Impaginazione impaginazione) {
        String alto = String.valueOf((char) 0xD800);
        String basso = String.valueOf((char) 0xDC00);

        assertThat(Testo.contieneCaratteriDiControllo("nome" + alto, impaginazione)).isTrue();
        assertThat(Testo.contieneCaratteriDiControllo(basso + "nome", impaginazione)).isTrue();
        assertThat(Testo.contieneCaratteriDiControllo("a" + basso + alto + "b", impaginazione)).isTrue();
        assertThat(Testo.contieneCaratteriDiControllo("Misura 😀 𐐀", impaginazione)).isFalse();
        assertThat(Testo.contieneCaratteriDiControllo(alto + basso, impaginazione)).isFalse();
    }
}
