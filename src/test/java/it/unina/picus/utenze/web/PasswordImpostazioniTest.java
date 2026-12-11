package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@Tag("unit")
@DisplayName("Password delle impostazioni del Banco da configurazione")
class PasswordImpostazioniTest {

    private static final String PASSWORD = "città-del-banco-2026";
    /** Il limite di BCrypt: oltre, i byte in più non contano. */
    private static final int BYTE_MASSIMI = 72;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    @ParameterizedTest(name = "tentativo «{0}»")
    @ValueSource(strings = {"   ", ""})
    @DisplayName("Vuota con la protezione spenta per scelta: non è configurata e nessun tentativo corrisponde")
    void vuotaConProtezioneSpenta(String tentativo) {
        var password = new PasswordImpostazioni(encoder, "", "spenta");

        assertThat(password.configurata()).as("configurata").isFalse();
        assertThat(password.corrisponde(tentativo)).as("corrisponde").isFalse();
    }

    @Test
    @DisplayName("Vuota senza una scelta esplicita: l'avvio si ferma e dice cosa impostare")
    void vuotaSenzaScelta() {
        assertThatIllegalStateException().isThrownBy(() -> new PasswordImpostazioni(encoder, "", "attiva"))
                .withMessageContainingAll("PICUS_IMPOSTAZIONI_PASSWORD", "PICUS_IMPOSTAZIONI_PROTEZIONE=spenta");
    }

    @ParameterizedTest(name = "password «{0}», protezione «{1}»")
    @CsvSource({"'', Spenta", "'', ''", PASSWORD + ", no"})
    @DisplayName("Un valore della protezione diverso da attiva o spenta ferma l'avvio, con o senza password")
    void protezioneNonValida(String valore, String protezione) {
        assertThatIllegalStateException().isThrownBy(() -> new PasswordImpostazioni(encoder, valore, protezione));
    }

    @Test
    @DisplayName("Con la password la protezione resta attiva anche se è stata scelta spenta")
    void passwordVinceSullaScelta() {
        assertThat(new PasswordImpostazioni(encoder, PASSWORD, "spenta").configurata()).isTrue();
    }

    @ParameterizedTest(name = "[{index}] {1}")
    @MethodSource("soloSpazi")
    @DisplayName("Fatta solo di spazi, anche lunga: l'avvio si ferma invece di spegnere la protezione")
    void soloSpazi(String valore, String descrizione) {
        assertThatIllegalStateException().isThrownBy(() -> new PasswordImpostazioni(encoder, valore, "attiva"));
    }

    static Stream<Arguments> soloSpazi() {
        return Stream.of(
                Arguments.of(" ", "uno spazio"),
                Arguments.of(" ".repeat(20), "venti spazi"),
                Arguments.of("\t".repeat(14), "quattordici tabulazioni"));
    }

    @Test
    @DisplayName("Configurata: corrisponde la stessa password, anche con lettere accentate")
    void confrontoConLaStessaPassword() {
        var password = new PasswordImpostazioni(encoder, PASSWORD, "attiva");

        assertThat(password.configurata()).as("configurata").isTrue();
        assertThat(password.corrisponde(PASSWORD)).as("stessa password").isTrue();
    }

    @ParameterizedTest(name = "tentativo «{0}»")
    @NullSource
    @ValueSource(strings = {"citta-del-banco-2026", PASSWORD + " ", ""})
    @DisplayName("Configurata: un tentativo diverso, anche solo per un accento o uno spazio, non corrisponde")
    void confrontoConUnTentativoDiverso(String tentativo) {
        var password = new PasswordImpostazioni(encoder, PASSWORD, "attiva");

        assertThat(password.corrisponde(tentativo)).isFalse();
    }

    @ParameterizedTest(name = "[{index}] {1}")
    @MethodSource("lunghezzeNonAmmesse")
    @DisplayName("Meno di 12 caratteri o oltre 72 byte: l'avvio si ferma")
    void lunghezzaNonAmmessa(String valore, String descrizione) {
        assertThatIllegalStateException().isThrownBy(() -> new PasswordImpostazioni(encoder, valore, "attiva"));
    }

    static Stream<Arguments> lunghezzeNonAmmesse() {
        return Stream.of(
                Arguments.of("corta-11ch!", "undici caratteri"),
                Arguments.of("è".repeat(37), "37 lettere accentate, 74 byte"));
    }

    @ParameterizedTest(name = "[{index}] {1}")
    @MethodSource("lunghezzeAmmesse")
    @DisplayName("Da 12 caratteri fino a 72 byte la password è configurata")
    void lunghezzaAmmessa(String valore, String descrizione) {
        assertThat(new PasswordImpostazioni(encoder, valore, "attiva").configurata()).isTrue();
    }

    static Stream<Arguments> lunghezzeAmmesse() {
        return Stream.of(
                Arguments.of("dodici-caratt", "tredici caratteri"),
                Arguments.of("a".repeat(BYTE_MASSIMI), "72 byte"));
    }

    @Test
    @DisplayName("Un tentativo oltre 72 byte non corrisponde, anche se l'inizio coincide")
    void tentativoTroppoLungo() {
        String base = "a".repeat(BYTE_MASSIMI);
        var password = new PasswordImpostazioni(encoder, base, "attiva");

        assertThat(password.corrisponde(base + "b")).isFalse();
    }
}
