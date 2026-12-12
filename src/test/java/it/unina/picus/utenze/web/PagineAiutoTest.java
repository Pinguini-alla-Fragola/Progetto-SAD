package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.attoparser.dom.Element;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.server.ResponseStatusException;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import it.unina.picus.shared.DocumentoHtml;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.web.ContenutoAiuto.VoceAiuto;
import it.unina.picus.utenze.web.TestataAccount.SezioneAccount;

/**
 * #425: menu Aiuto e manuale resi dai template veri, senza database. Per ogni ruolo si verificano destinazioni,
 * titolo e data di aggiornamento, lo stato «In arrivo», la navigazione da tastiera (indice, ancore, salto al
 * contenuto) e la vista su schermi piccoli; i collegamenti del manuale portano solo a sezioni esistenti della
 * dashboard del ruolo.
 */
@Tag("unit")
@DisplayName("#425 · Menu Aiuto e manuale d'uso")
class PagineAiutoTest {
    private static final SpringTemplateEngine MOTORE = motore();
    private static final List<String> AREE = List.of("banco", "opt", "operatore");
    /**
     * Dashboard di un'area, con la scheda facoltativa e la sezione: {@code /banco/dashboard?vista=archivio#richieste}.
     */
    private static final Pattern COLLEGAMENTO =
        Pattern.compile("/([a-z]+)/dashboard(?:\\?vista=([a-z-]+))?#([a-z-]+)");

    @Nested
    @DisplayName("Voce Aiuto del menu dell'account")
    class MenuAccount {

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("Il manuale è un collegamento con il solo titolo, senza versione, uguale per ogni ruolo")
        void manualeCollegato(RuoloUtente ruolo) {
            List<Element> link = linkAiuto(menu(ruolo, ContenutoAiuto.VOCI));

            assertThat(link).singleElement()
                .extracting(a -> a.getAttributeValue("href"), DocumentoHtml::testo)
                .containsExactly("/aiuto/manuale", "Manuale d’uso");
        }

        @Test
        @DisplayName("Le informative in attesa restano testo con «In arrivo», senza collegamenti inattivi")
        void informativeInArrivo() {
            List<String> righe = righeAiuto(menu(RuoloUtente.OPT, ContenutoAiuto.VOCI)).stream()
                .filter(riga -> DocumentoHtml.dentro(riga, "a").isEmpty())
                .map(DocumentoHtml::testo)
                .toList();

            assertThat(righe).containsExactly("Cookie policy In arrivo", "Privacy policy In arrivo");
        }

        @Test
        @DisplayName("Un contenuto pubblicato in seguito diventa collegamento, senza «In arrivo»")
        void contenutoPubblicato() {
            List<VoceAiuto> voci = List.of(new VoceAiuto("Manuale d’uso", true, "/aiuto/manuale"),
                new VoceAiuto("Privacy policy", true, "/aiuto/privacy-policy"));
            DocumentoHtml menu = menu(RuoloUtente.BANCO, voci);

            assertThat(linkAiuto(menu)).extracting(a -> a.getAttributeValue("href"))
                .containsExactly("/aiuto/manuale", "/aiuto/privacy-policy");
            assertThat(linkAiuto(menu)).extracting(DocumentoHtml::testo)
                .containsExactly("Manuale d’uso", "Privacy policy");
            assertThat(menu.conClasse("badge-anteprima")).as("nessun «In arrivo»").isEmpty();
        }

        private static DocumentoHtml menu(RuoloUtente ruolo, List<VoceAiuto> voci) {
            return DocumentoHtml.di(rendi("fragments/azioni-testata", Map.of("testataAccount", testata(ruolo, voci))));
        }

        private static List<Element> righeAiuto(DocumentoHtml menu) {
            Element aiuto = menu.conClasse("menu-account-aiuto").getFirst();
            assertThat(aiuto.getElementName()).isEqualTo("details");
            return DocumentoHtml.dentro(aiuto, "li");
        }

        private static List<Element> linkAiuto(DocumentoHtml menu) {
            return righeAiuto(menu).stream().flatMap(riga -> DocumentoHtml.dentro(riga, "a").stream()).toList();
        }
    }

    @Nested
    @DisplayName("Pagina del manuale")
    class Manuale {

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("Titolo e data di aggiornamento riconoscibili, senza versione, con un solo titolo principale")
        void titoloEData(RuoloUtente ruolo) {
            DocumentoHtml pagina = manuale(ruolo);

            assertThat(pagina.tutti("title")).extracting(DocumentoHtml::testo).containsExactly("Manuale d’uso · PICUS");
            assertThat(pagina.tutti("h1")).extracting(DocumentoHtml::testo).containsExactly("Manuale d’uso");
            assertThat(pagina.conClasse("manuale-versione")).as("nessuna versione").isEmpty();
            Element aggiornamento = pagina.conClasse("manuale-aggiornamento").getFirst();
            assertThat(DocumentoHtml.testo(aggiornamento)).isEqualTo("Aggiornato il 7 dicembre 2026");
            assertThat(DocumentoHtml.dentro(aggiornamento, "time"))
                .extracting(t -> t.getAttributeValue("datetime")).containsExactly("2026-12-07");
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("Lingua italiana, vista adatta ai telefoni e salto al contenuto principale")
        void accessibileEDaTelefono(RuoloUtente ruolo) {
            DocumentoHtml pagina = manuale(ruolo);

            assertThat(pagina.tutti("html").getFirst().getAttributeValue("lang")).isEqualTo("it");
            assertThat(pagina.tutti("meta")).anySatisfy(meta -> {
                assertThat(meta.getAttributeValue("name")).isEqualTo("viewport");
                assertThat(meta.getAttributeValue("content")).contains("width=device-width");
            });
            assertThat(pagina.conClasse("skip-link")).extracting(a -> a.getAttributeValue("href"))
                .containsExactly("#contenuto");
            assertThat(pagina.tutti("main")).extracting(m -> m.getAttributeValue("id")).containsExactly("contenuto");
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("L'indice porta a ogni sezione e ogni voce trova la sua: id unici, nessuna ancora rotta")
        void indiceCompleto(RuoloUtente ruolo) {
            DocumentoHtml pagina = manuale(ruolo);
            List<String> voci = DocumentoHtml.dentro(pagina.conClasse("manuale-indice").getFirst(), "a").stream()
                .map(a -> a.getAttributeValue("href"))
                .toList();
            List<String> sezioni = pagina.conClasse("manuale-sezione").stream()
                .map(s -> "#" + s.getAttributeValue("id"))
                .toList();

            assertThat(pagina.id()).doesNotHaveDuplicates();
            assertThat(voci).isEqualTo(sezioni);
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("Ogni sezione ha un titolo h2 che la nomina per i lettori di schermo")
        void sezioniConTitolo(RuoloUtente ruolo) {
            assertThat(manuale(ruolo).conClasse("manuale-sezione")).allSatisfy(sezione -> {
                assertThat(sezione.getElementName()).isEqualTo("section");
                assertThat(DocumentoHtml.dentro(sezione, "h2")).extracting(h -> h.getAttributeValue("id"))
                    .containsExactly(sezione.getAttributeValue("aria-labelledby"));
            });
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("Il capitolo è quello del ruolo, con esempi, e nessuna sezione degli altri ruoli")
        void soloIlCapitoloDelRuolo(RuoloUtente ruolo) {
            String area = area(ruolo);
            List<Element> sezioni = manuale(ruolo).conClasse("manuale-sezione");
            List<Element> delRuolo = sezioni.stream()
                .filter(s -> s.getAttributeValue("id").startsWith(area + "-"))
                .toList();

            List<Element> esempi = delRuolo.stream()
                .flatMap(s -> DocumentoHtml.dentro(s, "p").stream())
                .filter(p -> DocumentoHtml.haClasse(p, "manuale-esempio"))
                .toList();

            assertThat(delRuolo).as("sezioni del ruolo").isNotEmpty();
            assertThat(esempi).as("esempi nelle sezioni del ruolo").isNotEmpty();
            assertThat(sezioni).extracting(s -> s.getAttributeValue("id"))
                .noneMatch(id -> AREE.stream().filter(altra -> !altra.equals(area)).anyMatch(id::startsWith));
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("I collegamenti portano solo a sezioni e schede esistenti della dashboard del ruolo")
        void collegamentiAllaDashboardDelRuolo(RuoloUtente ruolo) {
            String area = area(ruolo);
            String dashboard = risorsa("templates/" + area + "/dashboard.html");

            List<String> collegamenti = collegamenti(ruolo);
            assertThat(collegamenti).isNotEmpty().allSatisfy(href -> assertThat(href).matches(COLLEGAMENTO));
            List<MatchResult> parti = collegamenti.stream().map(COLLEGAMENTO::matcher).filter(Matcher::matches)
                .map(Matcher::toMatchResult).toList();

            assertThat(parti).allSatisfy(parte -> {
                assertThat(parte.group(1)).as("area di %s", parte.group()).isEqualTo(area);
                assertThat(dashboard).as("sezione di %s", parte.group()).contains("id=\"" + parte.group(3) + "\"");
            });
            assertThat(parti).filteredOn(parte -> parte.group(2) != null).allSatisfy(parte -> assertThat(dashboard)
                .as("scheda di %s", parte.group()).contains("data-vista=\"" + parte.group(2) + "\""));
        }

        @Test
        @DisplayName("Archivio e Avvisi delle richieste si aprono sulla propria scheda, non sulla Coda")
        void collegamentiAlleSchedeDelleRichieste() {
            assertThat(collegamenti(RuoloUtente.BANCO))
                .contains("/banco/dashboard?vista=archivio#richieste", "/banco/dashboard?vista=avvisi#richieste");
        }

        private static List<String> collegamenti(RuoloUtente ruolo) {
            return manuale(ruolo).tutti("article").stream()
                .flatMap(articolo -> DocumentoHtml.dentro(articolo, "a").stream())
                .map(a -> a.getAttributeValue("href"))
                .toList();
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("Testata con il ritorno alla dashboard del ruolo e fogli e script che esistono")
        void testataERisorse(RuoloUtente ruolo) {
            DocumentoHtml pagina = manuale(ruolo);
            List<String> risorse = new ArrayList<>();
            pagina.tutti("link").stream().filter(l -> "stylesheet".equals(l.getAttributeValue("rel")))
                .forEach(l -> risorse.add(l.getAttributeValue("href")));
            pagina.tutti("script").forEach(s -> risorse.add(s.getAttributeValue("src")));

            assertThat(pagina.conClasse("nav-link")).extracting(a -> a.getAttributeValue("href"))
                .containsExactly("/" + area(ruolo) + "/dashboard");
            assertThat(risorse).contains("/css/aiuto.css", "/js/pagina-aiuto.js").allSatisfy(percorso ->
                assertThat(getClass().getResource("/static" + percorso)).as(percorso).isNotNull());
        }

        @ParameterizedTest(name = "«{0}»")
        @ValueSource(strings = {"cookie-policy", "privacy-policy", "inesistente"})
        @DisplayName("Un contenuto in arrivo o sconosciuto risponde 404")
        void nonPubblicato(String nome) {
            var controller = new AiutoController();
            var identita = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);

            assertThatThrownBy(() -> controller.contenuto(nome, identita, new ExtendedModelMap()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                    e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        }

        /** Il manuale di ogni ruolo si rende una volta sola: i test lo leggono senza modificarlo. */
        private static final Map<RuoloUtente, DocumentoHtml> MANUALI = new ConcurrentHashMap<>();

        private static DocumentoHtml manuale(RuoloUtente ruolo) {
            return MANUALI.computeIfAbsent(ruolo, Manuale::rendiManuale);
        }

        /** Il manuale come lo prepara il controller per un account del ruolo, reso dal template vero. */
        private static DocumentoHtml rendiManuale(RuoloUtente ruolo) {
            var modello = new ExtendedModelMap();
            String vista = new AiutoController()
                .contenuto("manuale", new IdentitaAutenticata(UUID.randomUUID(), ruolo), modello);
            assertThat(vista).isEqualTo("aiuto/manuale");
            Map<String, Object> variabili = new HashMap<>(modello);
            variabili.put("testataAccount", testata(ruolo, ContenutoAiuto.VOCI));
            return DocumentoHtml.di(rendi(vista, variabili));
        }
    }

    private static String area(RuoloUtente ruolo) {
        return ruolo.name().toLowerCase(Locale.ROOT);
    }

    private static TestataAccount testata(RuoloUtente ruolo, List<VoceAiuto> voci) {
        return new TestataAccount("Account di prova", "AP", null, "Ruolo di prova", area(ruolo),
            SezioneAccount.di(ruolo), "PINGUINI_ALLA_FRAGOLA", "CHIARO", OpzioniInterfaccia.TEMI,
            OpzioniInterfaccia.ASPETTI, voci);
    }

    private static String rendi(String vista, Map<String, Object> variabili) {
        var servlet = new MockServletContext();
        var scambio = JakartaServletWebApplication.buildApplication(servlet)
            .buildExchange(new MockHttpServletRequest(servlet, "GET", "/aiuto/manuale"), new MockHttpServletResponse());
        return MOTORE.process(vista, new WebContext(scambio, Locale.ITALIAN, variabili));
    }

    private static String risorsa(String percorso) {
        try (InputStream dati = PagineAiutoTest.class.getClassLoader().getResourceAsStream(percorso)) {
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
