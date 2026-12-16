package it.unina.picus.agenti.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;

@Tag("unit")
@Tag("task-603")
class DocumentiCustoditiRisorseTest {

    private static final String VALIDO = """
            {"client_id": "https://assistente.example/picus", "client_name": "Assistente",
             "redirect_uris": ["https://assistente.example/callback"], "token_endpoint_auth_method": "none"}""";

    @Test
    @DisplayName("Il documento custodito per Muse riceve il codice solo al ritorno di Meta")
    void muse() throws Exception {
        var custoditi = new DocumentiCustoditiRisorse(new PathMatchingResourcePatternResolver());

        var documento = custoditi.documento(URI.create("https://agent.meta.ai/muse"));

        assertThat(documento).hasValueSatisfying(muse -> {
            assertThat(muse.nome()).isEqualTo("Muse");
            assertThat(muse.host()).isEqualTo("agent.meta.ai");
            assertThat(muse.redirectUris()).containsExactly("https://agent.meta.ai/api/hatch/oauth/callback");
            assertThat(muse.originiCompletamento()).containsExactly("https://muse.ai");
        });
    }

    @Test
    @DisplayName("Solo l'identificativo esatto ha un documento custodito")
    void soloIdentificativoEsatto() throws Exception {
        var custoditi = new DocumentiCustoditiRisorse(risorse(VALIDO));

        assertThat(custoditi.documento(URI.create("https://assistente.example/picus"))).isPresent();
        assertThat(custoditi.documento(URI.create("https://assistente.example/picus/"))).isEmpty();
        assertThat(custoditi.documento(URI.create("https://altro.example/picus"))).isEmpty();
    }

    @Test
    @DisplayName("Un documento non valido o ripetuto ferma l'avvio")
    void nonValidiFermanoLAvvio() {
        String conSegreto = VALIDO.replace("\"none\"", "\"client_secret_basic\"");
        String senzaHttps = VALIDO.replace("https://assistente.example/picus", "http://assistente.example/picus");
        assertThatThrownBy(() -> new DocumentiCustoditiRisorse(risorse(conSegreto)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new DocumentiCustoditiRisorse(risorse(senzaHttps)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new DocumentiCustoditiRisorse(risorse("{non json")))
                .isInstanceOf(IllegalStateException.class);
        List<String> nonValide = List.of("\"http://muse.example\"", "\"https://muse.example/percorso\"",
                "\"muse\"", "7");
        for (String origine : nonValide) {
            String conOrigine = VALIDO.replace("}", ", \"origini_completamento\": [" + origine + "]}");
            assertThatThrownBy(() -> new DocumentiCustoditiRisorse(risorse(conOrigine))).as(origine)
                    .isInstanceOf(IllegalStateException.class);
        }
        assertThatThrownBy(() -> new DocumentiCustoditiRisorse(risorse(VALIDO, VALIDO)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ripetuto");
    }

    /** Risolve solo il percorso dei documenti custoditi, con questi contenuti al posto dei file. */
    private static ResourcePatternResolver risorse(String... documenti) {
        return new PathMatchingResourcePatternResolver() {
            @Override
            public Resource[] getResources(String percorso) {
                assertThat(percorso).isEqualTo(DocumentiCustoditiRisorse.PERCORSO);
                return Arrays.stream(documenti).map(json -> new ByteArrayResource(
                        json.getBytes(StandardCharsets.UTF_8), "documento di prova")).toArray(Resource[]::new);
            }
        };
    }
}
