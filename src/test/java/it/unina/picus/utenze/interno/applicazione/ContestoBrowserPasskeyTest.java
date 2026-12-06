package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.yubico.webauthn.data.ByteArray;

@Tag("unit")
class ContestoBrowserPasskeyTest {

    private static ByteArray dati(String json) {
        return new ByteArray(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void laPaginaDiPrimoLivelloEAmmessa() {
        assertThat(ContestoBrowserPasskey.primoLivello(dati("{\"type\":\"webauthn.get\"}"))).isTrue();
        assertThat(ContestoBrowserPasskey.primoLivello(dati("{\"crossOrigin\":false}"))).isTrue();
    }

    @Test
    void unFrameDiAltraOrigineERifiutato() {
        assertThat(ContestoBrowserPasskey.primoLivello(dati("{\"crossOrigin\":true}"))).isFalse();
        assertThat(ContestoBrowserPasskey.primoLivello(dati("{\"crossOrigin\":\"false\"}"))).isFalse();
        assertThat(ContestoBrowserPasskey.primoLivello(dati("{\"topOrigin\":\"https://altro.it\"}"))).isFalse();
    }

    @Test
    void datiIllegibiliSonoRifiutati() {
        assertThat(ContestoBrowserPasskey.primoLivello(dati("non json"))).isFalse();
        assertThat(ContestoBrowserPasskey.primoLivello(dati("[]"))).isFalse();
    }
}
