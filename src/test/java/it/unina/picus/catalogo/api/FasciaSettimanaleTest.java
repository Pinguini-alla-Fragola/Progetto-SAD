package it.unina.picus.catalogo.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;

/**
 * Test black box di FasciaSettimanale e OffertaOpt ricavati dal Javadoc (#655, criterio 1).
 *
 * Il contratto dichiara un intervallo settimanale in ora di Roma con precisione al minuto: giorno ISO da 1
 * (lunedì) a 7 (domenica), inizio incluso e fine esclusa in HH:mm, fine successiva all'inizio. I casi sono
 * scelti per classi di equivalenza e valori limite: i due estremi del giorno, il primo e l'ultimo minuto
 * della giornata, l'intervallo di un solo minuto, gli intervalli vuoti, invertiti, incompleti o con un
 * formato diverso da HH:mm.
 */
@DisplayName("#655 · Fascia settimanale: valori ammessi e limiti")
@Tag("unit")
@Tag("task-655")
class FasciaSettimanaleTest {

    @ParameterizedTest(name = "giorno {0} da {1} a {2}")
    @CsvSource({
        "1, 09:00, 11:00",
        "7, 14:00, 16:00",
        "3, 00:00, 00:01",
        "5, 23:58, 23:59",
        "2, 00:00, 23:59",
        "4, 21:45, 23:15"
    })
    @DisplayName("Giorni da lunedì a domenica e orari dal primo all'ultimo minuto della giornata sono accettati")
    void intervalliValidi(int giorno, String inizio, String fine) {
        var fascia = new FasciaSettimanale(giorno, inizio, fine);

        assertThat(fascia.giorno()).isEqualTo(giorno);
        assertThat(fascia.inizio()).isEqualTo(inizio);
        assertThat(fascia.fine()).isEqualTo(fine);
    }

    @ParameterizedTest(name = "giorno {0}")
    @ValueSource(ints = {0, 8, -1, Integer.MAX_VALUE})
    @DisplayName("Un giorno fuori da 1..7 è rifiutato")
    void giornoInesistente(int giorno) {
        assertThatIllegalArgumentException()
            .isThrownBy(() -> new FasciaSettimanale(giorno, "09:00", "11:00"))
            .withMessage("Indica un giorno della settimana");
    }

    @Test
    @DisplayName("Un intervallo incompleto, senza inizio o senza fine, è rifiutato")
    void intervalloIncompleto() {
        for (var fascia : List.of(new String[] {null, "11:00"}, new String[] {"09:00", null},
            new String[] {"", "11:00"}, new String[] {"09:00", ""})) {
            assertThatIllegalArgumentException()
                .isThrownBy(() -> new FasciaSettimanale(1, fascia[0], fascia[1]))
                .withMessage("Indica gli orari in HH:mm");
        }
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"9:00", "09:0", "24:00", "23:60", "09:00:00", "09.00", " 09:00", "09:00 ", "ab:cd", "-1:00"})
    @DisplayName("Un orario che non è HH:mm nella giornata è rifiutato, sia come inizio sia come fine")
    void formatoOrarioNonValido(String ora) {
        assertThatIllegalArgumentException()
            .isThrownBy(() -> new FasciaSettimanale(1, ora, "23:59"))
            .withMessage("Indica gli orari in HH:mm");
        assertThatIllegalArgumentException()
            .isThrownBy(() -> new FasciaSettimanale(1, "00:00", ora))
            .withMessage("Indica gli orari in HH:mm");
    }

    @ParameterizedTest(name = "da {0} a {1}")
    @CsvSource({
        "09:00, 09:00",
        "15:00, 12:00",
        "00:01, 00:00",
        "23:59, 23:58"
    })
    @DisplayName("Un intervallo vuoto o invertito è rifiutato: la fine deve seguire l'inizio")
    void intervalloVuotoOInvertito(String inizio, String fine) {
        assertThatIllegalArgumentException()
            .isThrownBy(() -> new FasciaSettimanale(2, inizio, fine))
            .withMessage("La fine deve essere successiva all’inizio");
    }

    @Test
    @DisplayName("Una fascia non attraversa la mezzanotte: la chiusura alle 00:00 è un intervallo invertito")
    void nessunaFasciaOltreMezzanotte() {
        assertThatIllegalArgumentException()
            .isThrownBy(() -> new FasciaSettimanale(5, "22:00", "00:00"))
            .withMessage("La fine deve essere successiva all’inizio");
        assertThat(new FasciaSettimanale(5, "22:00", "23:59").fine()).isEqualTo("23:59");
    }

    @Test
    @DisplayName("L'offerta conserva una copia immutabile delle fasce, anche se l'elenco originale cambia")
    void offertaConCopiaImmutabile() {
        var mattina = new FasciaSettimanale(1, "09:00", "11:00");
        var pomeriggio = new FasciaSettimanale(1, "14:00", "16:00");
        var fasce = new ArrayList<>(List.of(mattina, pomeriggio));

        var offerta = new OffertaOpt(7L, false, fasce);
        fasce.clear();

        assertThat(offerta.fasce()).containsExactly(mattina, pomeriggio);
        assertThat(offerta.fasce()).isUnmodifiable();
    }

    @Test
    @DisplayName("L'offerta storica da completare ha l'elenco delle fasce vuoto, ma non nullo")
    void offertaStoricaSenzaFasce() {
        assertThat(new OffertaOpt(7L, true, List.of()).fasce()).isEmpty();
        assertThatNullPointerException().isThrownBy(() -> new OffertaOpt(7L, true, null));
    }
}
