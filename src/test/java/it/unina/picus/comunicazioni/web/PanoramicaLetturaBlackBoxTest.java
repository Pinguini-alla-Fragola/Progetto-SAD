package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.attoparser.dom.Element;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.WebApplicationContext;

import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.DocumentoHtml;
import it.unina.picus.shared.ScenarioAccessi.Account;

/*
C7 della #324 (US-262, contratto della #680), parte HTTP: la panoramica del Banco, resa dal server, ha il riquadro
«Lettura delle comunicazioni» e carica, attraverso la catena di moduli servita dall'applicazione, il modulo che lo
riempie (area.js → avvio-dashboard.js → dashboard-banco.js → area-banco.js, che chiama riepilogo-lettura). Che il
modulo, eseguito, chiami riepilogo-lettura con filtri e ordine e mostri «Non misurabile» con emailConsegnate 0 lo
coprono già i test JS esistenti in src/test/js/panoramica-banco.test.mjs, citati nel report e non ripetuti qui.
*/
@Tag("US-262")
@DisplayName("US-262 · C7 · La panoramica del Banco carica il riquadro della lettura")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = ClicEmailHttp.POSTA_US262)
@Execution(ExecutionMode.SAME_THREAD)
class PanoramicaLetturaBlackBoxTest extends BlackBoxPostgresTest {

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private PostaDiProvaAvvisi posta;

    @Autowired
    private OrologioDiProva orologio;

    private ClicEmailHttp clic;

    @BeforeEach
    void prepara() {
        clic = new ClicEmailHttp(web, scenario, posta, orologio);
    }

    @Test
    @DisplayName("C7 · La panoramica renderizzata ha il riquadro «Lettura delle comunicazioni» e carica il modulo che"
            + " legge riepilogo-lettura")
    void panoramicaCaricaIlModulo() throws Exception {
        Account banco = scenario.banco();
        MockHttpServletResponse pagina = clic.come(banco, get("/banco/dashboard").accept(MediaType.TEXT_HTML));
        assertThat(pagina.getStatus()).isEqualTo(200);
        DocumentoHtml html = DocumentoHtml.di(pagina.getContentAsString(StandardCharsets.UTF_8));

        List<Element> riquadri = html.tutti("section").stream()
                .filter(s -> "pan-lettura-titolo".equals(s.getAttributeValue("aria-labelledby"))).toList();
        assertThat(riquadri).hasSize(1);
        assertThat(DocumentoHtml.dentro(riquadri.getFirst(), "h2")).singleElement()
                .satisfies(h2 -> assertThat(DocumentoHtml.testo(h2)).isEqualTo("Lettura delle comunicazioni"));
        assertThat(DocumentoHtml.dentro(riquadri.getFirst(), "div"))
                .anySatisfy(div -> assertThat(div.getAttributeValue("id")).isEqualTo("pan-lettura"));

        assertThat(html.tutti("script")).as("modulo d'avvio della pagina").anySatisfy(script -> {
            assertThat(script.getAttributeValue("type")).isEqualTo("module");
            assertThat(script.getAttributeValue("src")).endsWith("/js/area.js");
        });
        assertThat(html.tutti("link")).as("precaricamento del modulo del riquadro")
                .anySatisfy(link -> assertThat(link.getAttributeValue("href")).endsWith("/js/area-banco.js"));

        assertThat(modulo(banco, "/js/area.js")).contains("./avvio-dashboard.js");
        assertThat(modulo(banco, "/js/avvio-dashboard.js")).contains("import('./dashboard-banco.js')");
        assertThat(modulo(banco, "/js/dashboard-banco.js")).contains("from './area-banco.js'", "avviaAreaBanco");
        assertThat(modulo(banco, "/js/area-banco.js")).contains("/api/comunicazioni/riepilogo-lettura",
                "elencoLettura(byId('pan-lettura'))", "Non misurabile");
    }

    /** {@return il modulo JavaScript come lo serve l'applicazione} */
    private String modulo(Account banco, String percorso) throws Exception {
        MockHttpServletResponse risposta = clic.come(banco, get(percorso));
        assertThat(risposta.getStatus()).as(percorso).isEqualTo(200);
        return risposta.getContentAsString(StandardCharsets.UTF_8);
    }
}
