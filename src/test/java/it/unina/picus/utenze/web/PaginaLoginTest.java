package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import it.unina.picus.shared.DocumentoHtml;

/** Pagina di accesso: una sola frase di consenso sotto i pulsanti, nessun avviso sulla durata dell'accesso. */
@DisplayName("Pagina di accesso")
class PaginaLoginTest {
    private static final SpringTemplateEngine MOTORE = motore();

    @Test
    @DisplayName("Con le informative pubblicate, sotto i pulsanti c'è la frase di consenso con i due link")
    void consensoConInformative() {
        DocumentoHtml pagina = DocumentoHtml.di(rendi(true));

        var consenso = pagina.conClasse("auth-consenso");
        assertThat(consenso).hasSize(1);
        assertThat(DocumentoHtml.testo(consenso.getFirst()))
            .contains("Accedendo accetti la").contains("e confermi di aver letto la").contains("di PICUS.");
        assertThat(DocumentoHtml.dentro(consenso.getFirst(), "a")).extracting(a -> a.getAttributeValue("href"))
            .containsExactly("/aiuto/cookie-policy", "/aiuto/privacy-policy");
        assertThat(pagina.tutti("nav")).as("i link non stanno più in un elenco a parte").isEmpty();
    }

    @Test
    @DisplayName("Senza informative pubblicate la frase di consenso non compare")
    void senzaInformative() {
        DocumentoHtml pagina = DocumentoHtml.di(rendi(false));

        assertThat(pagina.conClasse("auth-consenso")).isEmpty();
    }

    @Test
    @DisplayName("La pagina non parla più della durata dell'accesso sul dispositivo")
    void senzaAvvisoDurata() {
        String html = rendi(true);

        assertThat(html).doesNotContain("resta connesso").doesNotContain("avviso-accesso");
    }

    private static String rendi(boolean informativeDisponibili) {
        var servlet = new MockServletContext();
        var scambio = JakartaServletWebApplication.buildApplication(servlet)
            .buildExchange(new MockHttpServletRequest(servlet, "GET", "/login"), new MockHttpServletResponse());
        Map<String, Object> variabili = Map.of("informativeDisponibili", informativeDisponibili,
            "durataAccessoPersistente", "30 giorni", "demo", false);
        return MOTORE.process("login", new WebContext(scambio, Locale.ITALIAN, variabili));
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
