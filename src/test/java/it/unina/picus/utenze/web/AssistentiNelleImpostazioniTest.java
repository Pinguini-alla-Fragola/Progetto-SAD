package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import it.unina.picus.shared.DocumentoHtml;

/** Gli assistenti AI si collegano dalle impostazioni del Banco e dal profilo di OPT e operatori, non dal menu. */
@DisplayName("Assistenti AI nelle impostazioni e nel profilo")
class AssistentiNelleImpostazioniTest {
    private static final SpringTemplateEngine MOTORE = motore();

    @Test
    @DisplayName("Il blocco del Banco ha il suo assistente in forma compatta, senza link alla vecchia pagina")
    void bloccoDelBanco() {
        DocumentoHtml banco = DocumentoHtml.di(MOTORE.process("fragments/assistenti-account", Set.of("banco"),
            contesto(Map.of())));

        assertThat(banco.tutti("h3")).extracting(h -> DocumentoHtml.testo(h).strip()).containsExactly("Il tuo assistente");
        assertThat(banco.tutti("section")).extracting(s -> s.getAttributeValue("data-modo")).containsExactly("compatto");
        assertThat(banco.tutti("a")).isEmpty();
    }

    @Test
    @DisplayName("Il menu dell'account non ha più la voce «Assistenti AI»")
    void menuSenzaAssistenti() {
        assertThat(risorsa("templates/fragments/azioni-testata.html")).doesNotContain("href=\"/assistenti\"");
    }

    @Test
    @DisplayName("La scheda del profilo mette prima le azioni da confermare e dice che il Banco vede i collegati")
    void schedaCompleta() {
        String html = MOTORE.process("fragments/assistenti-account", Set.of("scheda"), contesto(Map.of()));
        DocumentoHtml scheda = DocumentoHtml.di(html);

        assertThat(scheda.tutti("h3")).extracting(h -> DocumentoHtml.testo(h).strip())
            .containsExactly("Da confermare", "Collega il tuo assistente", "I tuoi assistenti");
        assertThat(scheda.tutti("summary")).extracting(s -> DocumentoHtml.testo(s).strip())
            .containsExactly("Come si fa?", "Collega un altro assistente", "Cosa resta fuori");
        assertThat(html).contains("Il Banco vede quali assistenti sono collegati e può scollegarli.");
        assertThat(scheda.tutti("a")).isEmpty();
    }

    @Test
    @DisplayName("Le impostazioni del Banco includono il suo assistente e la scheda dei collegati nei Logs")
    void inclusaNelBanco() {
        assertThat(risorsa("templates/fragments/impostazioni-e-profilo.html")).contains("fragments/assistenti-account :: banco",
            "data-vista=\"assistenti-collegati\"");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"templates/fragments/impostazioni-e-profilo.html", "templates/operatore/dashboard.html"})
    @DisplayName("Il profilo delle OPT e quello degli operatori hanno la scheda «Assistenti AI»")
    void schedaNelProfilo(String template) {
        assertThat(risorsa(template)).contains("id=\"profilo-tab-assistenti\"", "data-vista=\"assistenti\"",
            "fragments/impostazioni-e-profilo :: accessoEAssistenti");
    }

    @Test
    @DisplayName("Le schede comuni del profilo sono «Accesso all'account» e «Assistenti AI», con la scheda completa")
    void schedeComuniDelProfilo() {
        DocumentoHtml schede = DocumentoHtml.di(MOTORE.process("fragments/impostazioni-e-profilo",
            Set.of("accessoEAssistenti"), contesto(Map.of())));

        assertThat(schede.tutti("section").stream().filter(s -> "tabpanel".equals(s.getAttributeValue("role"))))
            .extracting(s -> s.getAttributeValue("id"), s -> s.getAttributeValue("aria-labelledby"))
            .containsExactly(tuple("profilo-accesso", "profilo-tab-accesso"),
                tuple("profilo-assistenti", "profilo-tab-assistenti"));
        assertThat(schede.tutti("h3")).extracting(h -> DocumentoHtml.testo(h).strip())
            .contains("Da confermare", "Collega il tuo assistente", "I tuoi assistenti");
    }

    private static WebContext contesto(Map<String, Object> variabili) {
        var servlet = new MockServletContext();
        var scambio = JakartaServletWebApplication.buildApplication(servlet)
            .buildExchange(new MockHttpServletRequest(servlet, "GET", "/"), new MockHttpServletResponse());
        return new WebContext(scambio, Locale.ITALIAN, variabili);
    }

    private static String risorsa(String percorso) {
        try (InputStream dati = AssistentiNelleImpostazioniTest.class.getClassLoader().getResourceAsStream(percorso)) {
            assertThat(dati).as(percorso).isNotNull();
            return new String(dati.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static SpringTemplateEngine motore() {
        var risolutore = new ClassLoaderTemplateResolver();
        risolutore.setPrefix("templates/");
        risolutore.setSuffix(".html");
        risolutore.setTemplateMode(TemplateMode.HTML);
        risolutore.setCharacterEncoding("UTF-8");
        var motore = new SpringTemplateEngine();
        motore.setTemplateResolver(risolutore);
        return motore;
    }
}
