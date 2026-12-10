package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.ui.ExtendedModelMap;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.ProfiliOperatore;

/**
 * #300, primo criterio, lato PICUS: il link «Stato dei servizi» della pagina di accesso porta alla pagina di stato
 * configurata con {@code PICUS_STATO_URL} (#298) e, senza un indirizzo valido, a {@code /stato/} dello stesso host,
 * che il reverse proxy instrada al servizio di stato. Si verificano i tre passaggi senza database: la configurazione,
 * il controller e il template.
 */
@Tag("unit")
@DisplayName("#300 · Link «Stato dei servizi» della pagina di accesso")
class LinkStatoServiziTest {
    private static final String PAGINA_LOCALE = "/stato/";
    private static final String STATO_PUBBLICO = "https://stato.example.org/stato/";
    private static final Pattern LINK = Pattern.compile("<a\\b[^>]*\\bhref=\"([^\"]*)\"[^>]*\\bdata-stato-servizi\\b");

    private static LinkStatoServizi configura(String valore) {
        return new ConfigurazioneStatoServizi().linkStatoServizi(valore);
    }

    @Nested
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("Configurazione picus.stato-servizi.url")
    class Configurazione {

        @ParameterizedTest(name = "«{0}»")
        @ValueSource(strings = {"", "   "})
        @DisplayName("Senza valore il link porta alla pagina dello stesso host, senza avvisi")
        void senzaValore(String valore, CapturedOutput log) {
            assertThat(configura(valore).indirizzo()).isEqualTo(PAGINA_LOCALE);
            assertThat(log).as("nessun avviso nel log").doesNotContain("PICUS_STATO_URL");
        }

        @ParameterizedTest(name = "«{0}»")
        @ValueSource(strings = {STATO_PUBBLICO, "http://stato.example.org:8090/stato/",
            "  https://stato.example.org/stato/  ", "HTTPS://stato.example.org/stato/"})
        @DisplayName("Un indirizzo http o https assoluto diventa il link, senza spazi intorno")
        void indirizzoValido(String valore) {
            assertThat(configura(valore).indirizzo()).isEqualTo(valore.strip());
        }

        @ParameterizedTest(name = "«{0}»")
        @ValueSource(strings = {"javascript:alert(1)", "data:text/html,stato", "ftp://stato.example.org/stato/",
            "//stato.example.org/stato/", "/stato/", "stato.example.org/stato/", "https:///stato/",
            "https://stato example.org/"})
        @DisplayName("Un valore che non è un indirizzo web assoluto lascia la pagina locale e lo segnala nel log")
        void indirizzoNonValido(String valore, CapturedOutput log) {
            assertThat(configura(valore).indirizzo()).isEqualTo(PAGINA_LOCALE);
            assertThat(log).as("avviso nel log").contains("PICUS_STATO_URL");
        }
    }

    @Test
    @DisplayName("Con la pagina su un altro host la CSP riceve il suo indirizzo; con quella locale nessuno")
    void connessioniPerLoStato() {
        var configurazione = new ConfigurazioneStatoServizi();

        assertThat(configurazione.connessioneStatoServizi(configura(STATO_PUBBLICO)).indirizzi())
            .as("pagina su un altro host").containsExactly(URI.create(STATO_PUBBLICO));
        assertThat(configurazione.connessioneStatoServizi(configura("")).indirizzi()).as("pagina locale").isEmpty();
    }

    @Test
    @DisplayName("La pagina di accesso riceve l'indirizzo configurato come urlStatoServizi")
    void controllerPassaIlLink() {
        var controller = new AreaController(mock(UtenzeApi.class), mock(AmministrazioneUtenze.class),
            mock(RiferimentiCatalogo.class), new MockEnvironment(), mock(SbloccoImpostazioniBanco.class),
            new LinkStatoServizi(STATO_PUBBLICO), mock(ProfiliOperatore.class));
        var modello = new ExtendedModelMap();

        assertThat(controller.login(null, modello)).isEqualTo("login");
        assertThat(modello).containsEntry("urlStatoServizi", STATO_PUBBLICO);
    }

    @Nested
    @DisplayName("Template login.html")
    class Template {

        /** Il motore dei template si prepara una volta sola: ogni test rende la pagina con le sue variabili. */
        private static final SpringTemplateEngine MOTORE = motore();

        @Test
        @DisplayName("Con un indirizzo configurato il link «Stato dei servizi» punta lì")
        void linkConfigurato() {
            assertThat(linkStatoServizi(Map.of("urlStatoServizi", STATO_PUBBLICO))).containsExactly(STATO_PUBBLICO);
        }

        @Test
        @DisplayName("Senza attributo il link resta la pagina dello stesso host")
        void linkPredefinito() {
            assertThat(linkStatoServizi(Map.of())).containsExactly(PAGINA_LOCALE);
        }

        @Test
        @DisplayName("Il valore è scritto come attributo HTML con l'escape")
        void valoreConEscape() {
            assertThat(linkStatoServizi(Map.of("urlStatoServizi", "https://stato.example.org/?a=1&b=2")))
                .containsExactly("https://stato.example.org/?a=1&amp;b=2");
        }

        /** {@code href} dei collegamenti «Stato dei servizi» nella pagina di accesso resa dal template vero. */
        private static List<String> linkStatoServizi(Map<String, Object> variabili) {
            var servlet = new MockServletContext();
            var scambio = JakartaServletWebApplication.buildApplication(servlet)
                .buildExchange(new MockHttpServletRequest(servlet, "GET", "/login"), new MockHttpServletResponse());
            String html = MOTORE.process("login", new WebContext(scambio, Locale.ITALIAN, variabili));

            return LINK.matcher(html).results().map(link -> link.group(1)).toList();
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
}
