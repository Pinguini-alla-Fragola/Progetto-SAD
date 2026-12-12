package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Le password comuni sono rifiutate all'attivazione e al recupero anche se abbastanza lunghe. */
@Tag("unit")
@DisplayName("Password comuni rifiutate")
class PasswordComuniTest {

    @ParameterizedTest(name = "rifiutata: {0}")
    @ValueSource(strings = {"qwerty123456", "1q2w3e4r5t6y", "QWERTY123456", " password1234 ", "111111111111"})
    @DisplayName("Una password dell'elenco è rifiutata, senza distinguere maiuscole e spazi ai lati")
    void passwordComuneRifiutata(String password) {
        assertThatThrownBy(() -> PoliticaPassword.verifica(password))
                .isInstanceOf(PasswordNonValidaException.class)
                .hasMessageContaining("troppo comune")
                .hasMessageNotContaining(password.strip());
    }

    @ParameterizedTest(name = "accettata: {0}")
    @ValueSource(strings = {"cavallo-batteria-graffetta", "Una frase lunga e personale", "qwerty1234567"})
    @DisplayName("Una password lunga che non è nell'elenco resta accettata")
    void passwordNonComuneAccettata(String password) {
        assertThatCode(() -> PoliticaPassword.verifica(password)).doesNotThrowAnyException();
    }
}
