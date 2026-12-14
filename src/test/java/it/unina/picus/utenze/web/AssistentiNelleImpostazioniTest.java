package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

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
    @DisplayName("La voce porta alla pagina degli assistenti con il titolo nella classe scelta")
    void voce() {
        DocumentoHtml voce = DocumentoHtml.di(MOTORE.process("fragments/assistenti-account",
            Set.of("voce"), contesto(Map.of("classeTitolo", "impostazioni-gruppo"))));

        assertThat(voce.tutti("h3")).extracting(h -> h.getAttributeValue("class")).containsExactly("impostazioni-gruppo");
        assertThat(voce.tutti("a")).extracting(a -> a.getAttributeValue("href")).containsExactly("/assistenti");
    }

    @Test
    @DisplayName("Il menu dell'account non ha più la voce «Assistenti AI»")
    void menuSenzaAssistenti() {
        assertThat(risorsa("templates/fragments/azioni-testata.html")).doesNotContain("href=\"/assistenti\"");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"templates/fragments/anteprime.html", "templates/operatore/dashboard.html"})
    @DisplayName("Impostazioni del Banco, profilo delle OPT e profilo degli operatori includono la voce")
    void inclusa(String template) {
        assertThat(risorsa(template)).contains("fragments/assistenti-account :: voce(");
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
