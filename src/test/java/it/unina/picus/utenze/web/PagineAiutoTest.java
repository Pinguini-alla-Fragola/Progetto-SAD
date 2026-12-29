package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.server.ResponseStatusException;

import it.unina.picus.shared.DocumentoHtml;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.web.ContenutoAiuto.VoceAiuto;
import it.unina.picus.utenze.web.TestataAccount.SezioneAccount;

/**
 * #425: menu Aiuto, manuale e informative resi dai template veri senza database. I collegamenti del manuale
 * portano solo a sezioni esistenti della dashboard del ruolo. Le informative si leggono anche prima dell'accesso.
 */
@Tag("unit")
@DisplayName("#425 · Menu Aiuto, manuale d'uso e informative")
class PagineAiutoTest {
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
        @DisplayName("Ogni ruolo trova tre collegamenti con il solo titolo e nessuna voce «In arrivo»")
        void collegamentiDelMenu(RuoloUtente ruolo) {
            DocumentoHtml menu = menu(ruolo, ContenutoAiuto.voci(true));
            List<Element> link = linkAiuto(menu);

            assertThat(link).extracting(a -> a.getAttributeValue("href"))
                .containsExactly("/aiuto/manuale", "/aiuto/cookie-policy", "/aiuto/privacy-policy");
            assertThat(link).extracting(DocumentoHtml::testo)
                .containsExactly("Manuale d’uso", "Cookie policy", "Privacy policy");
            assertThat(menu.conClasse("badge-anteprima")).isEmpty();
        }

        @Test
        @DisplayName("Una voce non pubblicata resta testo con «In arrivo», senza collegamento")
        void contenutoInArrivo() {
            DocumentoHtml menu = menu(RuoloUtente.OPT, List.of(new VoceAiuto("Guida di prova", false, "")));
            assertThat(righeAiuto(menu)).extracting(DocumentoHtml::testo).containsExactly("Guida di prova In arrivo");
            assertThat(linkAiuto(menu)).isEmpty();
        }

        private static DocumentoHtml menu(RuoloUtente ruolo, List<VoceAiuto> voci) {
            return DocumentoHtml.di(rendi("fragments/azioni-testata",
                Map.of(TestataAccountInterceptor.ATTRIBUTO, testata(ruolo, voci))));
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

    @ParameterizedTest(name = "{1}")
    @CsvSource({"cookie-policy, Cookie policy, /aiuto/privacy-policy, 2026-12-14",
        "privacy-policy, Privacy policy, /aiuto/cookie-policy, 2026-12-22"})
    @DisplayName("Le informative indicano data e stato di prova e rimandano agli altri testi anche senza account")
    void informativa(String nome, String titolo, String altra, String data) {
        DocumentoHtml pagina = contenuto(nome, new ExtendedModelMap());
        assertThat(pagina.tutti("h1")).extracting(DocumentoHtml::testo).containsExactly(titolo);
        assertThat(pagina.tutti("time")).extracting(t -> t.getAttributeValue("datetime")).contains(data);
        assertThat(DocumentoHtml.testo(pagina.tutti("main").getFirst()))
            .contains("Versione di prova")
            .doesNotContain("pixel", "immagine invisibile", "misurazione");
        assertThat(pagina.tutti("a")).extracting(a -> a.getAttributeValue("href"))
            .contains(altra).doesNotContain("/legale/informativa", "/account/preferenze-email");
        verificaAccessibilita(pagina);
        verificaIndice(pagina);
        verificaTitoli(pagina);
    }

    @Test
    @DisplayName("La Cookie policy lascia visibili le scelte e raccoglie i nomi tecnici nei dettagli")
    void dettagliCookie() {
        DocumentoHtml pagina = contenuto("cookie-policy", new ExtendedModelMap());
        assertThat(pagina.tutti("details")).hasSize(1);
        Element dettagli = pagina.tutti("details").getFirst();
        assertThat(dettagli.hasAttribute("open")).isFalse();
        assertThat(DocumentoHtml.dentro(dettagli, "summary")).extracting(DocumentoHtml::testo)
            .containsExactly("Dettagli tecnici dei cookie e degli strumenti di memorizzazione");
        assertThat(DocumentoHtml.dentro(dettagli, "th")).filteredOn(e -> "row".equals(e.getAttributeValue("scope")))
            .extracting(DocumentoHtml::testo).containsExactly("JSESSIONID", "PICUS_RESTA_CONNESSO");
        assertThat(DocumentoHtml.dentro(dettagli, "code")).containsExactlyElementsOf(pagina.tutti("code"));
        assertThat(DocumentoHtml.testo(dettagli)).contains("localStorage", "sessionStorage", "picus.sidebar",
            "picus.lista.", "picus:invio-pendente:", "picus:invio-da-verificare:", "picus.pagina-aggiornata",
            "picus.ricaricaVersione", "30 giorni", "picus:bozza-comunicazione:", "7 giorni");
        assertThat(DocumentoHtml.testo(pagina.tutti("article").getFirst()))
            .contains("scegli Esci", "30 minuti", "8 ore", "senza chiedertelo prima", "il primo clic",
                "non aggiunge cookie", "direttamente in PICUS")
            .doesNotContain("HttpOnly", "SameSite", "Secure");
    }

    @Test
    @DisplayName("La Privacy policy distingue servizi esterni, clic dall’email, conferma di lettura e diritti")
    void informazioniPrivacy() {
        DocumentoHtml pagina = contenuto("privacy-policy", new ExtendedModelMap());
        assertThat(DocumentoHtml.testo(pagina.tutti("article").getFirst()))
            .contains("Photon", "GitHub", "Google Firebase Cloud Messaging", "Assistenti AI",
                "PICUS non registra l’apertura", "email di solo testo", "data e l’ora del primo clic",
                "a quanti destinatari PICUS ha inviato", "primo invio riuscito", "Il riepilogo non mostra i nomi",
                "Nei gruppi piccoli", "Il clic non è una conferma di lettura",
                "Confermo la lettura", "il codice del link", "ancora stabilire per quanto tempo",
                "Diritto di opposizione", "entro un mese")
            .doesNotContain("chiave pubblica", "photon.komoot.io", "10 destinatari", "168 ore", "12 mesi",
                "Email e privacy");
    }

    @Test
    @DisplayName("Un contenuto sconosciuto risponde 404")
    void sconosciuto() {
        assertThatThrownBy(() -> controllerDemo().contenuto("inesistente", new ExtendedModelMap()))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("La Privacy policy dice dove si confermano le azioni di un assistente")
    void confermaDelleAzioniDellAssistente() {
        DocumentoHtml pagina = contenuto("privacy-policy", new ExtendedModelMap());

        assertThat(DocumentoHtml.testo(pagina.tutti("main").getFirst()))
            .contains("Partono solo se le confermi entro 10 minuti, in PICUS o, quando è permesso, nella chat "
                + "dell’assistente. La conferma nella chat passa dal servizio esterno. "
                + "L’assistente può segnare come lette le tue notifiche senza conferma.");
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
            assertThat(DocumentoHtml.testo(aggiornamento)).isEqualTo("Aggiornato il 21 dicembre 2026");
            assertThat(DocumentoHtml.dentro(aggiornamento, "time"))
                .extracting(t -> t.getAttributeValue("datetime")).containsExactly("2026-12-21");
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("Lingua italiana, vista adatta ai telefoni e salto al contenuto principale")
        void accessibileEDaTelefono(RuoloUtente ruolo) {
            verificaAccessibilita(manuale(ruolo));
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("L'indice porta a ogni sezione e ogni voce trova la sua: id unici, nessuna ancora rotta")
        void indiceCompleto(RuoloUtente ruolo) {
            verificaIndice(manuale(ruolo));
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("Ogni sezione ha un titolo h2 che la nomina per i lettori di schermo")
        void sezioniConTitolo(RuoloUtente ruolo) {
            verificaTitoli(manuale(ruolo));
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
            String dashboard = TemplateDiProva.risorsa("templates/" + area + "/dashboard.html");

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

        @Test
        @DisplayName("L'OPT apre «Richieste inviate» e «Richieste di disponibilità» ognuna sulla propria scheda")
        void collegamentiAlleSchedeDelleRichiesteOpt() {
            assertThat(collegamenti(RuoloUtente.OPT))
                .contains("/opt/dashboard?vista=mie#richieste", "/opt/dashboard?vista=assegnazioni#richieste")
                .doesNotContain("/opt/dashboard#richieste");
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("Solo il Banco ha la mappa, con due sedi e spiegazioni disponibili anche senza script")
        void esempioMappa(RuoloUtente ruolo) {
            DocumentoHtml pagina = manuale(ruolo);
            if (ruolo != RuoloUtente.BANCO) {
                assertThat(pagina.conClasse("guida-mappa")).isEmpty();
                return;
            }

            Element mappa = pagina.conClasse("guida-mappa").getFirst();
            assertThat(DocumentoHtml.dentro(mappa, "button"))
                .extracting(t -> t.getAttributeValue("aria-controls"))
                .containsExactly("esempio-sede", "esempio-municipio");
            assertThat(pagina.id()).contains("banco-mappa", "esempio-sede", "esempio-municipio");
            assertThat(DocumentoHtml.testo(pagina.conClasse("guida-legenda").getFirst()))
                .contains("Sede di Pozzuoli", "Municipio di Quarto");
            assertThat(DocumentoHtml.dentro(mappa, "img")).singleElement().satisfies(img -> {
                assertThat(img.getAttributeValue("alt")).contains("Pozzuoli", "Quarto");
                assertThat(getClass().getResource("/static" + img.getAttributeValue("src"))).isNotNull();
            });
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("L’indice contiene i capitoli operativi e non rimanda alle vecchie preferenze sulle aperture")
        void istruzioniAggiornate(RuoloUtente ruolo) {
            DocumentoHtml pagina = manuale(ruolo);
            assertThat(pagina.id()).contains("accesso", "dati-personali");
            String testo = DocumentoHtml.testo(pagina.tutti("article").getFirst());
            assertThat(testo).doesNotContain("Email e privacy", "Misurazione delle aperture");
            if (ruolo != RuoloUtente.BANCO) {
                assertThat(pagina.id()).contains(area(ruolo) + "-pratiche", area(ruolo) + "-disponibilita");
                assertThat(testo).contains("Confermo la lettura", "Il clic sul pulsante");
            }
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

        /** Il manuale di ogni ruolo si rende una volta sola: i test lo leggono senza modificarlo. */
        private static final Map<RuoloUtente, DocumentoHtml> MANUALI = new ConcurrentHashMap<>();

        private static DocumentoHtml manuale(RuoloUtente ruolo) {
            return MANUALI.computeIfAbsent(ruolo, Manuale::rendiManuale);
        }

        /** Il manuale come lo prepara il controller per un account del ruolo, reso dal template vero. */
        private static DocumentoHtml rendiManuale(RuoloUtente ruolo) {
            var modello = new ExtendedModelMap();
            modello.addAttribute("testataAccount", testata(ruolo, ContenutoAiuto.voci(true)));
            return contenuto("manuale", modello);
        }
    }

    private static AiutoController controllerDemo() {
        var ambiente = new MockEnvironment();
        ambiente.setActiveProfiles("demo");
        return new AiutoController(new InformativeAiuto(ambiente));
    }

    private static DocumentoHtml contenuto(String nome, ExtendedModelMap modello) {
        modello.addAttribute("durataAccessoPersistente", "30 giorni");
        String vista = controllerDemo().contenuto(nome, modello);
        assertThat(vista).isEqualTo("aiuto/" + nome);
        return DocumentoHtml.di(rendi(vista, modello));
    }

    private static void verificaAccessibilita(DocumentoHtml pagina) {
        assertThat(pagina.tutti("html").getFirst().getAttributeValue("lang")).isEqualTo("it");
        assertThat(pagina.tutti("meta")).anySatisfy(meta -> {
            assertThat(meta.getAttributeValue("name")).isEqualTo("viewport");
            assertThat(meta.getAttributeValue("content")).contains("width=device-width");
        });
        assertThat(pagina.conClasse("skip-link")).extracting(a -> a.getAttributeValue("href"))
            .containsExactly("#contenuto");
        assertThat(pagina.tutti("main")).extracting(m -> m.getAttributeValue("id")).containsExactly("contenuto");
    }

    private static void verificaIndice(DocumentoHtml pagina) {
        List<String> voci = DocumentoHtml.dentro(pagina.conClasse("manuale-indice").getFirst(), "a").stream()
            .map(a -> a.getAttributeValue("href"))
            .toList();
        List<String> sezioni = pagina.conClasse("manuale-sezione").stream()
            .map(s -> "#" + s.getAttributeValue("id"))
            .toList();

        assertThat(pagina.id()).doesNotHaveDuplicates();
        assertThat(voci).isNotEmpty().isEqualTo(sezioni);
    }

    private static void verificaTitoli(DocumentoHtml pagina) {
        assertThat(pagina.conClasse("manuale-sezione")).allSatisfy(sezione -> {
            assertThat(sezione.getElementName()).isEqualTo("section");
            assertThat(sezione.getAttributeValue("aria-labelledby")).isNotBlank();
            assertThat(DocumentoHtml.dentro(sezione, "h2")).extracting(h -> h.getAttributeValue("id"))
                .containsExactly(sezione.getAttributeValue("aria-labelledby"));
        });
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
        return TemplateDiProva.rendi(vista, "/" + vista, variabili);
    }
}
