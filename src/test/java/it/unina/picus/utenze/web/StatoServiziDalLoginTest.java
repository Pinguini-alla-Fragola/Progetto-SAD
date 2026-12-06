package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.attoparser.ParseException;
import org.attoparser.config.ParseConfiguration;
import org.attoparser.dom.DOMMarkupParser;
import org.attoparser.dom.Document;
import org.attoparser.dom.Element;
import org.attoparser.dom.INestableNode;
import org.attoparser.dom.INode;
import org.attoparser.dom.Text;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * #300, primo criterio, su PICUS: dalla pagina di accesso, senza sessione, il link «Stato servizi» apre la pagina
 * di stato e le sue risorse. Nel contesto di prova {@code PICUS_STATO_URL} è vuoto, quindi il link porta alla pagina
 * dello stesso host; il caso con il servizio indipendente configurato è in {@link LinkStatoServiziTest}.
 */
@IntegrazionePostgresql
@DisplayName("#300 · Pagina di stato raggiungibile dal link della pagina di accesso")
class StatoServiziDalLoginTest {
    private static final URI BASE = URI.create("http://localhost/");

    @Autowired
    private MockMvc mvc;

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/login", "/login?error", "/login?logout"})
    @DisplayName("Senza sessione la pagina di accesso mostra un solo link «Stato servizi», alla pagina di stato")
    void linkNellaPaginaDiAccesso(String percorso) throws Exception {
        MvcResult accesso = mvc.perform(get(percorso)).andReturn();

        assertThat(accesso.getResponse().getStatus()).isEqualTo(200);
        assertThat(linkStatoServizi(documento(accesso))).containsExactly(ConfigurazioneStatoServizi.PAGINA_LOCALE);
    }

    @Test
    @DisplayName("Seguendo il link senza sessione si aprono la pagina, il suo stile e il suo script")
    void linkSeguitoSenzaSessione() throws Exception {
        String link = linkStatoServizi(documento(mvc.perform(get("/login")).andReturn())).getFirst();
        URI pagina = BASE.resolve(link);

        MvcResult stato = mvc.perform(get(pagina.getPath())).andReturn();
        MockHttpServletResponse risposta = stato.getResponse();
        assertThat(risposta.getStatus()).as("pagina di stato dal link").isEqualTo(200);
        assertThat(risposta.getContentType()).startsWith("text/html");
        assertThat(testo(documento(stato))).contains("Stato dei servizi");
        assertThat(stato.getRequest().getSession(false)).as("sessione aperta dalla pagina di stato").isNull();

        List<String> risorse = risorse(documento(stato));
        assertThat(risorse).contains("stato.css", "stato.js");
        for (String risorsa : risorse) {
            String percorso = pagina.resolve(risorsa).getPath();
            assertThat(mvc.perform(get(percorso)).andReturn().getResponse().getStatus())
                .as("%s dalla pagina di stato (%s)", risorsa, percorso).isEqualTo(200);
        }
    }

    @Test
    @DisplayName("Dalla pagina di stato il link «Accedi a PICUS» riporta alla pagina di accesso")
    void ritornoAllAccesso() throws Exception {
        Document stato = documento(mvc.perform(get(ConfigurazioneStatoServizi.PAGINA_LOCALE)).andReturn());

        List<String> accesso = elementi(stato).stream()
            .filter(e -> e.elementNameMatches("a") && e.hasAttribute("data-link-accesso"))
            .map(e -> e.getAttributeValue("href"))
            .toList();
        assertThat(accesso).containsExactly("/login");
        assertThat(mvc.perform(get(accesso.getFirst())).andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    /** {@code href} dei link il cui testo è «Stato servizi». */
    private static List<String> linkStatoServizi(Document pagina) {
        return elementi(pagina).stream()
            .filter(e -> e.elementNameMatches("a") && testo(e).strip().equals("Stato servizi"))
            .map(e -> e.getAttributeValue("href"))
            .toList();
    }

    /** Fogli di stile, script e file dei dati indicati dalla pagina di stato. */
    private static List<String> risorse(Document pagina) {
        List<String> risorse = new ArrayList<>();
        for (Element elemento : elementi(pagina)) {
            if (elemento.elementNameMatches("link") && "stylesheet".equals(elemento.getAttributeValue("rel"))) {
                risorse.add(elemento.getAttributeValue("href"));
            } else if (elemento.elementNameMatches("script") && elemento.hasAttribute("src")) {
                risorse.add(elemento.getAttributeValue("src"));
            }
        }
        return risorse;
    }

    private static Document documento(MvcResult esito) throws Exception {
        return documento(esito.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** Documento HTML letto con il parser dei template Thymeleaf. */
    private static Document documento(String html) throws ParseException {
        return new DOMMarkupParser(ParseConfiguration.htmlConfiguration()).parse("pagina", html);
    }

    /** Il nodo, se è un elemento, e tutti gli elementi che contiene, in ordine. */
    private static List<Element> elementi(INestableNode radice) {
        List<Element> trovati = new ArrayList<>();
        if (radice instanceof Element elemento) {
            trovati.add(elemento);
        }
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof INestableNode annidato) {
                trovati.addAll(elementi(annidato));
            }
        }
        return trovati;
    }

    /** Testo visibile del nodo: i commenti non contano. */
    private static String testo(INestableNode radice) {
        StringBuilder testo = new StringBuilder();
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof Text parte) {
                testo.append(parte.getContent()).append(' ');
            } else if (figlio instanceof INestableNode annidato) {
                testo.append(testo(annidato)).append(' ');
            }
        }
        return testo.toString().replaceAll("\\s+", " ");
    }
}
