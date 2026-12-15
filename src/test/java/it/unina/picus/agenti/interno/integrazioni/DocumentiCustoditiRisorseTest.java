package it.unina.picus.agenti.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

class DocumentiCustoditiRisorseTest {

    private static final String VALIDO = """
            {"client_id": "https://assistente.example/picus", "client_name": "Assistente",
             "redirect_uris": ["https://assistente.example/callback"], "token_endpoint_auth_method": "none"}""";

    @Test
    @DisplayName("Il documento custodito per Muse riceve il codice solo al ritorno di Meta")
    void muse() throws Exception {
        var documento = new DocumentiCustoditiRisorse().documento(URI.create("https://agent.meta.ai/muse"));

        assertThat(documento).hasValueSatisfying(muse -> {
            assertThat(muse.nome()).isEqualTo("Muse");
            assertThat(muse.host()).isEqualTo("agent.meta.ai");
            assertThat(muse.redirectUris()).containsExactly("https://agent.meta.ai/api/hatch/oauth/callback");
        });
    }

    @Test
    @DisplayName("Solo l'identificativo esatto ha un documento custodito")
    void soloIdentificativoEsatto() {
        var custoditi = new DocumentiCustoditiRisorse(file(VALIDO));

        assertThat(custoditi.documento(URI.create("https://assistente.example/picus"))).isPresent();
        assertThat(custoditi.documento(URI.create("https://assistente.example/picus/"))).isEmpty();
        assertThat(custoditi.documento(URI.create("https://altro.example/picus"))).isEmpty();
    }

    @Test
    @DisplayName("Un documento non valido o ripetuto ferma l'avvio")
    void nonValidiFermanoLAvvio() {
        String conSegreto = VALIDO.replace("\"none\"", "\"client_secret_basic\"");
        assertThatThrownBy(() -> new DocumentiCustoditiRisorse(file(conSegreto)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new DocumentiCustoditiRisorse(file(VALIDO.replace("https://assistente.example/picus",
                "http://assistente.example/picus")))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new DocumentiCustoditiRisorse(file("{non json")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new DocumentiCustoditiRisorse(file(VALIDO), file(VALIDO)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ripetuto");
    }

    private static ByteArrayResource file(String json) {
        return new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8), "documento di prova");
    }
}
