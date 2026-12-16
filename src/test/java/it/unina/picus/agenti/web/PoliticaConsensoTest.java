package it.unina.picus.agenti.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("Assistenti AI: politica dei contenuti della pagina del consenso")
@Tag("unit")
@Tag("task-603")
class PoliticaConsensoTest {

    @Test
    @DisplayName("È la politica di tutte le pagine, con il solo ritorno all'assistente in form-action")
    void comeLeAltrePagine() {
        assertThat(PoliticaConsenso.per("https://assistente.example/callback?x=1", List.of())).isEqualTo(
                "default-src 'self'; img-src 'self' data:; object-src 'none'; base-uri 'self'; "
                        + "form-action 'self' https://assistente.example; frame-ancestors 'none'");
    }

    @ParameterizedTest
    @CsvSource({
        "https://Assistente.Example:8443/cb, https://assistente.example:8443",
        "http://127.0.0.1:51234/cb, http://127.0.0.1:51234",
        "http://[::1]:3000/cb, http:",
        "com.example.app:/cb, com.example.app:"})
    @DisplayName("La destinazione è l'origine del ritorno; per le app e per IPv6 solo lo schema")
    void destinazione(String ritorno, String attesa) {
        assertThat(PoliticaConsenso.per(ritorno, List.of())).contains("form-action 'self' " + attesa + ";");
    }

    @Test
    @DisplayName("Le origini di completamento del client seguono il ritorno, senza aprire le altre origini HTTPS")
    void originiDiCompletamento() {
        String politica = PoliticaConsenso.per("https://agent.meta.ai/api/hatch/oauth/callback",
                List.of("https://muse.ai"));

        assertThat(politica).contains("form-action 'self' https://agent.meta.ai https://muse.ai;")
                .doesNotContain("https:;");
    }
}
