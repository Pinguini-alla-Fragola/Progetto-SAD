package it.unina.picus.utenze.web;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

/**
 * Template Thymeleaf veri resi senza Spring né database, e risorse del classpath lette come testo.
 *
 * <p>Un solo motore per tutti i test: Thymeleaf tiene in cache i template già letti, quindi ogni classe che rende la
 * testata o le pagine di aiuto non li rilegge.</p>
 */
final class TemplateDiProva {

    private static final SpringTemplateEngine MOTORE = motore();

    private TemplateDiProva() {
    }

    /**
     * Rende la vista come per una richiesta GET al percorso indicato.
     *
     * @param vista nome della vista, per esempio {@code fragments/azioni-testata}
     * @param percorso percorso della richiesta, per esempio {@code /banco/dashboard}
     * @param variabili modello della vista
     */
    static String rendi(String vista, String percorso, Map<String, Object> variabili) {
        var servlet = new MockServletContext();
        var scambio = JakartaServletWebApplication.buildApplication(servlet)
            .buildExchange(new MockHttpServletRequest(servlet, "GET", percorso), new MockHttpServletResponse());
        return MOTORE.process(vista, new WebContext(scambio, Locale.ITALIAN, variabili));
    }

    /** Testo UTF-8 di una risorsa del classpath, per esempio {@code static/css/picus.css}: deve esistere. */
    static String risorsa(String percorso) {
        try (InputStream dati = TemplateDiProva.class.getClassLoader().getResourceAsStream(percorso)) {
            if (dati == null) {
                throw new IllegalArgumentException("Risorsa assente dal classpath: " + percorso);
            }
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
