package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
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
@Tag("unit")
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
    @Tag("task-318")
    @DisplayName("Il modulo offre accesso con password e recupero anche prima dell’avvio di WebAuthn")
    void alternativeAllaPasskey() {
        DocumentoHtml pagina = DocumentoHtml.di(rendi(false));

        assertThat(pagina.tutti("form")).as("modulo di accesso").singleElement().satisfies(modulo -> {
            assertThat(DocumentoHtml.dentro(modulo, "input")).as("campi per le credenziali")
                    .extracting(campo -> campo.getAttributeValue("name")).contains("username", "password");
            assertThat(DocumentoHtml.dentro(modulo, "button")).as("la passkey non invia il modulo")
                    .extracting(p -> p.getAttributeValue("id"), p -> p.getAttributeValue("type"))
                    .contains(tuple("btnLogin", "submit"), tuple("btnPasskey", "button"));
            assertThat(DocumentoHtml.dentro(modulo, "a")).as("link per il recupero")
                    .extracting(link -> link.getAttributeValue("href")).contains("/recupera");
        });
    }

    @Test
    @Tag("task-535")
    @DisplayName("La pagina non parla più della durata dell'accesso sul dispositivo")
    void senzaAvvisoDurata() {
        String html = rendi(true);

        assertThat(DocumentoHtml.di(html).tutti("input")).as("nessuna casella di adesione")
                .extracting(campo -> campo.getAttributeValue("type")).doesNotContain("checkbox");
        assertThat(html).as("nessun avviso di durata").doesNotContain("resta connesso", "avviso-accesso");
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
