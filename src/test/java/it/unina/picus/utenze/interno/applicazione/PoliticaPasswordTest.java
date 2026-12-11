package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/*
Regola concordata per la nuova password (US #33, AC5), la stessa dell'attivazione: almeno 12 caratteri Unicode e al
massimo 72 byte UTF-8. I limiti sono scritti qui come valori e non letti da PoliticaPassword: se la regola cambiasse,
questi test devono fallire.
*/
@Tag("unit")
@DisplayName("Regola della nuova password: 12 caratteri, 72 byte (#33)")
class PoliticaPasswordTest {

    private static final String EMOJI = "😀"; // fuori dal piano base: 1 carattere, 2 unità UTF-16, 4 byte

    static Stream<Arguments> accettate() {
        return Stream.of(
                Arguments.of("12 caratteri ASCII", "a".repeat(12)),
                Arguments.of("72 byte ASCII", "a".repeat(72)),
                Arguments.of("36 caratteri da 2 byte (72 byte)", "è".repeat(36)),
                Arguments.of("12 simboli fuori dal piano base (48 byte)", EMOJI.repeat(12)),
                Arguments.of("spazi interni", "una frase con spazi"));
    }

    @ParameterizedTest(name = "accettata: {0}")
    @MethodSource("accettate")
    void passwordConforme(String caso, String password) {
        assertThatCode(() -> PoliticaPassword.verifica(password)).as(caso).doesNotThrowAnyException();
    }

    static Stream<Arguments> mancanti() {
        return Stream.of(
                Arguments.of("assente", null),
                Arguments.of("vuota", ""),
                Arguments.of("solo spazi", " ".repeat(20)));
    }

    @ParameterizedTest(name = "rifiutata: {0}")
    @MethodSource("mancanti")
    void passwordMancante(String caso, String password) {
        assertThatThrownBy(() -> PoliticaPassword.verifica(password))
                .as(caso)
                .isInstanceOf(PasswordNonValidaException.class)
                .hasMessageContaining("obbligatoria");
    }

    static Stream<Arguments> rifiutate() {
        return Stream.of(
                Arguments.of("11 caratteri", "a".repeat(11), "almeno 12 caratteri"),
                Arguments.of("6 simboli fuori dal piano base: 12 unità UTF-16 ma 6 caratteri", EMOJI.repeat(6),
                        "almeno 12 caratteri"),
                Arguments.of("11 simboli fuori dal piano base", EMOJI.repeat(11), "almeno 12 caratteri"),
                Arguments.of("73 byte ASCII", "a".repeat(73), "72 byte"),
                Arguments.of("37 caratteri da 2 byte (74 byte)", "è".repeat(37), "72 byte"),
                Arguments.of("19 simboli fuori dal piano base (76 byte)", EMOJI.repeat(19), "72 byte"),
                Arguments.of("testo molto lungo", "a".repeat(100_000), "72 byte"));
    }

    @ParameterizedTest(name = "rifiutata: {0}")
    @MethodSource("rifiutate")
    void passwordNonConforme(String caso, String password, String cosaCorreggere) {
        assertThatThrownBy(() -> PoliticaPassword.verifica(password))
                .as(caso)
                .isInstanceOf(PasswordNonValidaException.class)
                .hasMessageContaining(cosaCorreggere)
                .as("il messaggio non riporta la password")
                .hasMessageNotContaining(password);
    }

    @Test
    @DisplayName("Il limite è in byte UTF-8: 72 byte con caratteri misti passano, uno in più no")
    void confineInByteConCaratteriMisti() {
        String settantadue = "è".repeat(30) + "a".repeat(12); // 60 + 12 byte
        assertThat(settantadue.getBytes(StandardCharsets.UTF_8)).hasSize(72);

        assertThatCode(() -> PoliticaPassword.verifica(settantadue)).doesNotThrowAnyException();
        assertThatThrownBy(() -> PoliticaPassword.verifica(settantadue + "a"))
                .isInstanceOf(PasswordNonValidaException.class);
    }

    @Test
    @DisplayName("L'errore resta un IllegalArgumentException, come si aspetta chi gestiva l'attivazione")
    void compatibileConLaGestioneDellAttivazione() {
        assertThat(new PasswordNonValidaException("x")).isInstanceOf(IllegalArgumentException.class);
    }

    // parole del contesto (SEC-112)

    static Stream<Arguments> conParoleDelContesto() {
        return Stream.of(
                Arguments.of("parte locale dell'email", "mario.rossi2026!"),
                Arguments.of("parola della parte locale", "Rossi-e-la-sua-casa"),
                Arguments.of("parola del nome, maiuscole diverse", "parrocchiaSANGIOVANNI"),
                Arguments.of("nome del servizio", "la-mia-Picus-sicura"),
                Arguments.of("Banco", "bancoalimentare12"),
                Arguments.of("alimentare", "Alimentare!-2026"));
    }

    @ParameterizedTest(name = "rifiutata: {0}")
    @MethodSource("conParoleDelContesto")
    void rifiutaLeParoleDelContesto(String caso, String password) {
        assertThatThrownBy(
                () -> PoliticaPassword.verifica(password, "mario.rossi@picus.test", "Parrocchia San Giovanni"))
                .as(caso)
                .isInstanceOf(PasswordNonValidaException.class)
                .hasMessageContaining("non deve contenere il tuo nome");
    }

    @Test
    @DisplayName("Parole di meno di 4 caratteri e il dominio dell'email non contano")
    void paroleCorteEDominioIgnorati() {
        assertThatCode(() -> PoliticaPassword.verifica("opt-San-Rua-esempio", "opt@esempio.it", "San Rua"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Senza nome vale comunque l'email; la regola di base resta prima di tutto")
    void senzaNome() {
        assertThatCode(() -> PoliticaPassword.verifica("Password-di-prova-1", "a.b@picus.test", null))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> PoliticaPassword.verifica("corta", "a.b@picus.test", null))
                .isInstanceOf(PasswordNonValidaException.class)
                .hasMessageContaining("almeno 12 caratteri");
    }
}
