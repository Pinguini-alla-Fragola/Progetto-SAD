package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.yubico.webauthn.data.ByteArray;

@Tag("unit")
@DisplayName("Contesto del browser nella cerimonia delle passkey")
class ContestoBrowserPasskeyTest {

    private static ByteArray dati(String json) {
        return new ByteArray(json.getBytes(StandardCharsets.UTF_8));
    }

    @ParameterizedTest(name = "ammessa: {0}")
    @ValueSource(strings = {"{\"type\":\"webauthn.get\"}", "{\"crossOrigin\":false}"})
    @DisplayName("La pagina di primo livello è ammessa")
    void laPaginaDiPrimoLivelloEAmmessa(String datiClient) {
        assertThat(ContestoBrowserPasskey.primoLivello(dati(datiClient))).isTrue();
    }

    @ParameterizedTest(name = "rifiutata: {0}")
    @ValueSource(strings = {
            // frame di altra origine
            "{\"crossOrigin\":true}", "{\"crossOrigin\":\"false\"}", "{\"topOrigin\":\"https://altro.it\"}",
            // dati illeggibili
            "non json", "[]"})
    @DisplayName("Un frame di altra origine o dati illeggibili sono rifiutati")
    void frameDiAltraOrigineODatiIllegibiliSonoRifiutati(String datiClient) {
        assertThat(ContestoBrowserPasskey.primoLivello(dati(datiClient))).isFalse();
    }
}
