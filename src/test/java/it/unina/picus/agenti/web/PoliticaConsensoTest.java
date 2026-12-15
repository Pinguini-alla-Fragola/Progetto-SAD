package it.unina.picus.agenti.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("Assistenti AI: politica dei contenuti della pagina del consenso")
class PoliticaConsensoTest {

    @Test
    @DisplayName("È la politica di tutte le pagine; form-action ammette anche i redirect HTTPS dopo il ritorno")
    void comeLeAltrePagine() {
        assertThat(PoliticaConsenso.per("https://assistente.example/callback?x=1")).isEqualTo(
                "default-src 'self'; img-src 'self' data:; object-src 'none'; base-uri 'self'; "
                        + "form-action 'self' https:; frame-ancestors 'none'");
    }

    @ParameterizedTest
    @CsvSource({
        "https://Assistente.Example:8443/cb, https:",
        "http://127.0.0.1:51234/cb, https: http://127.0.0.1:51234",
        "http://[::1]:3000/cb, https: http:",
        "com.example.app:/cb, https: com.example.app:"})
    @DisplayName("Oltre a HTTPS, il ritorno in loopback o in uno schema privato; per IPv6 solo lo schema")
    void destinazione(String ritorno, String attesa) {
        assertThat(PoliticaConsenso.per(ritorno)).contains("form-action 'self' " + attesa + ";");
    }
}
