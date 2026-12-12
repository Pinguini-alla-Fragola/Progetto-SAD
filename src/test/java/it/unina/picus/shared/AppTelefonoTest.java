package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Solo l'app per iPhone e Android riceve la barra delle sezioni in basso; il browser del telefono no. */
@Tag("unit")
@DisplayName("App per telefono")
class AppTelefonoTest {

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) AppleWebKit/605.1.15 PICUS-App/1.0.3 (iOS)",
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) Chrome/140.0 Mobile Safari/537.36 PICUS-App/1.0.3 (Android)"
    })
    @DisplayName("L'app per iPhone e Android si riconosce dal segno nello user agent")
    void app(String agente) {
        assertThat(AppTelefono.daApp(agente)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) AppleWebKit/605.1.15 Version/26.1 Mobile Safari/604.1",
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) Chrome/140.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/140.0 Electron/38.0 PICUS-App/1.0.3 (Windows)",
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) Electron/38.0 PICUS-App/1.0.3 (macOS)"
    })
    @DisplayName("Il browser del telefono e l'app per computer tengono il menu laterale")
    void browserEComputer(String agente) {
        assertThat(AppTelefono.daApp(agente)).isFalse();
    }

    @Test
    @DisplayName("Senza user agent la pagina è quella del browser")
    void senzaAgente() {
        assertThat(AppTelefono.daApp(null)).isFalse();
        assertThat(AppTelefono.daApp("")).isFalse();
    }
}
