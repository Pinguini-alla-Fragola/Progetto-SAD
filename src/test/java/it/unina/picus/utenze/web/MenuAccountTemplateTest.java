package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.attoparser.dom.Element;
import org.attoparser.dom.INestableNode;
import org.attoparser.dom.INode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount.Intestazione;
import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;

/**
 * Test di unità della #381 sul menu dell'account reso dal template vero, senza database (story #378, criteri 1, 2,
 * 3, 4, 6 e 7; criterio di completamento 1 della #381).
 *
 * Il frammento fragments/azioni-testata viene reso con Thymeleaf a partire dai dati che l'intercettore prepara per
 * ogni ruolo. L'uso con mouse, tastiera e touch si verifica sulla struttura: ogni comando è un controllo nativo
 * (pulsante, collegamento, radio, summary) raggiungibile con Tab e azionabile con Invio, Spazio o un tocco, senza
 * tabindex negativi né gestori legati al solo passaggio del puntatore; il pannello è un popover del browser, che lo
 * chiude con Esc o con un tocco fuori e riporta il focus al cerchio; tema e aspetto sono gruppi di radio con legenda,
 * che si percorrono con le frecce. La parte sulle dimensioni legge scrivania.css per telefono, tablet e computer.
 */
@Tag("task-381")
@Tag("unit")
@DisplayName("#381 Menu dell'account reso dal template")
class MenuAccountTemplateTest {

    private static final SpringTemplateEngine MOTORE = motore();
    private static final UUID ACCOUNT = UUID.fromString("7e5d3c1b-9a8f-4e6d-b2c0-1a3e5f7b9d2c");
    private static final Set<String> CONTROLLI_NATIVI = Set.of("a", "button", "input", "summary");

    @Nested
    @DisplayName("Cerchio e pannello")
    class CerchioEPannello {

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("CA-01 Il cerchio è un pulsante con le iniziali che apre il pannello del menu, con un nome"
            + " accessibile")
        void cerchio(RuoloUtente ruolo) {
            DocumentoHtml menu = menuPredefinito(ruolo);

            Element cerchio = unico(menu.tutti("button").stream()
                .filter(b -> "menu-account".equals(b.getAttributeValue("popovertarget"))).toList());
            assertThat(cerchio.getAttributeValue("type")).isEqualTo("button");
            assertThat(cerchio.getAttributeValue("aria-haspopup")).isEqualTo("dialog");
            assertThat(cerchio.getAttributeValue("aria-label")).isEqualTo("Menu dell’account Caritas Napoli");
            assertThat(DocumentoHtml.testo(cerchio)).isEqualTo("CN");
            assertThat(DocumentoHtml.haClasse(cerchio, "account-cerchio")).isTrue();
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("CA-01 Il pannello è un popover con ruolo di dialogo, nome, ruolo dell'account e una sola istanza")
        void pannelloDelMenu(RuoloUtente ruolo) {
            DocumentoHtml menu = menuPredefinito(ruolo);

            Element pannello = pannello(menu);
            assertThat(pannello.hasAttribute("popover")).isTrue();
            assertThat(pannello.getAttributeValue("role")).isEqualTo("dialog");
            assertThat(pannello.getAttributeValue("aria-label")).isEqualTo("Menu dell’account");
            Element chi = unico(menu.conClasse("menu-account-chi"));
            assertThat(DocumentoHtml.dentro(chi, "strong")).extracting(DocumentoHtml::testo)
                .containsExactly("Caritas Napoli");
            assertThat(DocumentoHtml.testo(chi)).startsWith("CN").endsWith(nomeRuolo(ruolo));
            assertThat(menu.id()).doesNotHaveDuplicates();
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("CA-01 Mouse, tastiera e touch: solo controlli nativi, nessun tabindex negativo né comandi al"
            + " passaggio")
        void controlliNativi(RuoloUtente ruolo) {
            Element pannello = pannello(menuPredefinito(ruolo));

            List<Element> interni = interni(pannello);
            assertThat(interni).noneMatch(e -> e.hasAttribute("onclick") || e.hasAttribute("onmouseover")
                || e.hasAttribute("onmouseenter") || e.hasAttribute("onmousedown"));
            assertThat(interni).filteredOn(e -> e.hasAttribute("tabindex"))
                .allSatisfy(e -> assertThat(Integer.parseInt(e.getAttributeValue("tabindex"))).isNotNegative());
            assertThat(interni).filteredOn(e -> e.hasAttribute("data-sezione") || e.hasAttribute("data-esci")
                    || e.hasAttribute("data-scelta") || "summary".equals(e.getElementName()))
                .hasSize(1 + 1 + TemaInterfaccia.values().length + AspettoInterfaccia.values().length + 1)
                .allSatisfy(e -> assertThat(CONTROLLI_NATIVI).contains(e.getElementName()))
                .noneMatch(e -> e.hasAttribute("disabled"));
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("CA-01 Il menu ha, in ordine, la voce personale, Tema, Aspetto, Aiuto ed Esci")
        void ordineDelleVoci(RuoloUtente ruolo) {
            DocumentoHtml menu = menuPredefinito(ruolo);

            List<String> voci = interni(pannello(menu)).stream()
                .filter(e -> e.hasAttribute("data-sezione") || "legend".equals(e.getElementName())
                    || "summary".equals(e.getElementName()) || e.hasAttribute("data-esci"))
                .map(DocumentoHtml::testo)
                .toList();
            assertThat(voci).containsExactly(TestataAccount.SezioneAccount.di(ruolo).etichetta(), "Tema", "Aspetto",
                "Aiuto", "Esci");
        }

        @Test
        @DisplayName("Senza account autenticato, come prima dell'accesso, non c'è nessun menu")
        void senzaAccount() {
            String html = rendi(Map.of());

            assertThat(html).doesNotContain("menu-account").doesNotContain("account-cerchio");
        }

        @Test
        @DisplayName("Il menu carica il suo modulo, che collega tema, aspetto e uscita")
        void modulo() {
            DocumentoHtml menu = menuPredefinito(RuoloUtente.BANCO);

            assertThat(menu.tutti("script")).anySatisfy(script -> {
                assertThat(script.getAttributeValue("src")).isEqualTo("/js/avvio-menu-account.js");
                assertThat(script.getAttributeValue("type")).isEqualTo("module");
            });
            assertThat(getClass().getResource("/static/js/avvio-menu-account.js")).isNotNull();
            assertThat(getClass().getResource("/static/js/menu-account.js")).isNotNull();
        }
    }

    @Nested
    @DisplayName("Voce personale: Impostazioni o Profilo")
    class VocePersonale {

        @ParameterizedTest(name = "{0} -> {1}")
        @CsvSource({
            "BANCO,     Impostazioni, /banco/dashboard#impostazioni,  banco/dashboard,     impostazioni",
            "OPT,       Profilo,      /opt/dashboard#profilo,         opt/dashboard,       profilo",
            "OPERATORE, Profilo,      /operatore/dashboard#sicurezza, operatore/dashboard, sicurezza"
        })
        @DisplayName("CA-02/CA-03 La prima voce porta alla sezione del ruolo, che esiste nella sua dashboard, e riceve"
            + " il focus")
        void destinazione(RuoloUtente ruolo, String etichetta, String indirizzo, String dashboard, String sezione) {
            DocumentoHtml menu = menuPredefinito(ruolo);

            Element voce = unico(DocumentoHtml.dentro(pannello(menu), "a").stream()
                .filter(a -> a.hasAttribute("data-sezione")).toList());
            assertThat(voce.getAttributeValue("href")).isEqualTo(indirizzo);
            assertThat(DocumentoHtml.testo(voce)).isEqualTo(etichetta);
            assertThat(voce.hasAttribute("autofocus")).as("focus alla prima voce quando il menu si apre").isTrue();
            assertThat(risorsa("templates/" + dashboard + ".html")).contains("id=\"" + sezione + "\"");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"OPT", "OPERATORE"})
        @DisplayName("CA-02 OPT e Operatore non hanno la voce Impostazioni")
        void niente(RuoloUtente ruolo) {
            DocumentoHtml menu = menuPredefinito(ruolo);

            assertThat(DocumentoHtml.testo(pannello(menu))).doesNotContain("Impostazioni");
        }
    }

    @Nested
    @DisplayName("Tema e aspetto")
    class TemaEAspetto {

        @ParameterizedTest(name = "{0} {1}")
        @CsvSource({
            "PINGUINI_ALLA_FRAGOLA, CHIARO",
            "PINGUINI_ALLA_FRAGOLA, AUTOMATICO",
            "BANCO_ALIMENTARE,      SCURO",
            "BANCO_ALIMENTARE,      AUTOMATICO"
        })
        @DisplayName("CA-04 Il menu mostra selezionati il tema e l'aspetto salvati, uno solo per gruppo")
        void sceltaSelezionata(TemaInterfaccia tema, AspettoInterfaccia aspetto) {
            DocumentoHtml menu = menu(RuoloUtente.OPT, null, tema, aspetto);

            assertThat(selezionati(menu, "tema-interfaccia")).containsExactly(tema.name());
            assertThat(selezionati(menu, "aspetto-interfaccia")).containsExactly(aspetto.name());
        }

        @Test
        @DisplayName("CA-04 Ogni gruppo ha la sua legenda e una radio per ogni voce dell'elenco, con il nome"
            + " nell'etichetta")
        void gruppiDiRadio() {
            DocumentoHtml menu = menuPredefinito(RuoloUtente.BANCO);

            List<Element> gruppi = interni(pannello(menu)).stream()
                .filter(e -> "fieldset".equals(e.getElementName())).toList();
            assertThat(gruppi).extracting(g -> DocumentoHtml.testo(DocumentoHtml.dentro(g, "legend").getFirst()))
                .containsExactly("Tema", "Aspetto");
            assertGruppo(gruppi.get(0), "tema-interfaccia", "tema",
                List.of("PINGUINI_ALLA_FRAGOLA", "BANCO_ALIMENTARE"),
                List.of("Pinguini alla Fragola", "Banco Alimentare della Campania"));
            assertGruppo(gruppi.get(1), "aspetto-interfaccia", "aspetto", List.of("CHIARO", "SCURO", "AUTOMATICO"),
                List.of("Chiaro", "Scuro", "Automatico"));
        }

        @Test
        @DisplayName("CA-04 Ogni tema mostra i suoi tre campioni di colore, nascosti ai lettori di schermo")
        void campioni() {
            DocumentoHtml menu = menuPredefinito(RuoloUtente.BANCO);

            List<Element> campioni = menu.conClasse("tema-campioni");
            assertThat(campioni).extracting(c -> c.getAttributeValue("data-campioni"))
                .containsExactly("PINGUINI_ALLA_FRAGOLA", "BANCO_ALIMENTARE");
            assertThat(campioni).allSatisfy(c -> {
                assertThat(c.getAttributeValue("aria-hidden")).isEqualTo("true");
                assertThat(DocumentoHtml.dentro(c, "i")).hasSize(3);
            });
        }

        @Test
        @DisplayName("Il motivo di un salvataggio non riuscito viene annunciato: zona di stato vuota all'apertura")
        void zonaDiStato() {
            DocumentoHtml menu = menuPredefinito(RuoloUtente.BANCO);

            Element esito = unico(menu.conClasse("menu-account-esito"));
            assertThat(esito.getAttributeValue("role")).isEqualTo("status");
            assertThat(esito.hasAttribute("data-esito-menu")).isTrue();
            assertThat(DocumentoHtml.testo(esito)).isEmpty();
        }

        private void assertGruppo(Element gruppo, String nome, String scelta, List<String> codici, List<String> nomi) {
            List<Element> radio = DocumentoHtml.dentro(gruppo, "input");
            assertThat(radio).allSatisfy(r -> {
                assertThat(r.getAttributeValue("type")).isEqualTo("radio");
                assertThat(r.getAttributeValue("name")).isEqualTo(nome);
                assertThat(r.getAttributeValue("data-scelta")).isEqualTo(scelta);
            });
            assertThat(radio).extracting(r -> r.getAttributeValue("value")).containsExactlyElementsOf(codici);
            assertThat(DocumentoHtml.dentro(gruppo, "label")).extracting(DocumentoHtml::testo)
                .containsExactlyElementsOf(nomi)
                .allSatisfy(testo -> assertThat(testo).isNotBlank());
            assertThat(DocumentoHtml.dentro(gruppo, "label"))
                .allSatisfy(etichetta -> assertThat(DocumentoHtml.dentro(etichetta, "input")).hasSize(1));
        }
    }

    @Nested
    @DisplayName("Aiuto ed Esci")
    class AiutoEdEsci {

        @Test
        @DisplayName("CA-06 Aiuto si apre da tastiera; le voci in arrivo sono segnalate e restano testo, senza"
            + " collegamenti")
        void aiuto() {
            DocumentoHtml menu = menuPredefinito(RuoloUtente.OPT);

            Element aiuto = unico(menu.conClasse("menu-account-aiuto"));
            assertThat(aiuto.getElementName()).isEqualTo("details");
            assertThat(DocumentoHtml.testo(DocumentoHtml.dentro(aiuto, "summary").getFirst())).isEqualTo("Aiuto");
            for (Element riga : DocumentoHtml.dentro(aiuto, "li")) {
                boolean inArrivo = DocumentoHtml.testo(riga).endsWith("In arrivo");
                assertThat(DocumentoHtml.dentro(riga, "a")).as(DocumentoHtml.testo(riga)).hasSize(inArrivo ? 0 : 1);
            }
            assertThat(DocumentoHtml.dentro(aiuto, "li")).extracting(DocumentoHtml::testo)
                .contains("Cookie policy In arrivo", "Privacy policy In arrivo");
        }

        @Test
        @DisplayName("CA-06 Ogni voce di Aiuto è segnalata: o è un collegamento o porta «In arrivo», mai un"
            + " collegamento morto")
        void nessunCollegamentoMorto() {
            DocumentoHtml menu = menuPredefinito(RuoloUtente.BANCO);

            for (Element a : DocumentoHtml.dentro(unico(menu.conClasse("menu-account-aiuto")), "a")) {
                assertThat(a.getAttributeValue("href")).startsWith("/aiuto/").isNotEqualTo("/aiuto/");
            }
            assertThat(menu.conClasse("badge-anteprima")).extracting(DocumentoHtml::testo)
                .containsOnly("In arrivo")
                .hasSize((int) ContenutoAiuto.VOCI.stream().filter(v -> !v.pubblicata()).count());
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(RuoloUtente.class)
        @DisplayName("CA-07 Esci è un pulsante del menu per ogni ruolo, l'ultima voce")
        void esci(RuoloUtente ruolo) {
            DocumentoHtml menu = menuPredefinito(ruolo);

            Element esci = unico(menu.tutti("button").stream().filter(b -> b.hasAttribute("data-esci")).toList());
            assertThat(esci.getAttributeValue("type")).isEqualTo("button");
            assertThat(DocumentoHtml.testo(esci)).isEqualTo("Esci");
            List<Element> voci = interni(pannello(menu)).stream()
                .filter(e -> DocumentoHtml.haClasse(e, "menu-account-voce")).toList();
            assertThat(voci.getLast()).isSameAs(esci);
        }
    }

    @Nested
    @DisplayName("Foto dell'OPT")
    class Foto {

        @Test
        @DisplayName("CA-01 Una OPT con foto la mostra nel cerchio, decorativa, con le iniziali sotto per ripiego")
        void conFoto() {
            DocumentoHtml menu = menu(RuoloUtente.OPT, 1_733_000_000L, TemaInterfaccia.PREDEFINITO,
                AspettoInterfaccia.PREDEFINITO);

            assertThat(menu.tutti("img")).isNotEmpty().allSatisfy(img -> {
                assertThat(img.getAttributeValue("src"))
                    .isEqualTo("/api/erogatori/opt/" + ACCOUNT + "/foto?v=1733000000");
                assertThat(img.getAttributeValue("alt")).isEmpty();
                assertThat(img.hasAttribute("hidden")).isFalse();
            });
        }

        @Test
        @DisplayName("CA-01 Una OPT senza foto mostra le iniziali: l'immagine resta nascosta")
        void senzaFoto() {
            DocumentoHtml menu = menuPredefinito(RuoloUtente.OPT);

            assertThat(menu.tutti("img")).isNotEmpty()
                .allSatisfy(img -> assertThat(img.hasAttribute("hidden")).isTrue());
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"BANCO", "OPERATORE"})
        @DisplayName("CA-01 Banco e Operatore hanno solo le iniziali")
        void soloIniziali(RuoloUtente ruolo) {
            assertThat(menuPredefinito(ruolo).tutti("img"))
                .isEmpty();
        }
    }

    @Nested
    @DisplayName("Dimensioni su telefono, tablet e computer")
    class Dimensioni {

        private static final FoglioDiStile SCRIVANIA = FoglioDiStile.risorsa("/css/scrivania.css");
        private static final Pattern LARGHEZZA =
            Pattern.compile("min\\(([\\d.]+rem), calc\\(100vw - ([\\d.]+rem)\\)\\)");

        @ParameterizedTest(name = "{0}")
        @CsvSource({
            ".account-cerchio,         width",
            ".account-cerchio,         height",
            ".menu-account-voce,       min-height",
            ".menu-account-tema,       min-height",
            ".menu-account-aspetto,    min-height",
            ".menu-account-aiuto-voce, min-height"
        })
        @DisplayName("CA-01 Touch: ogni bersaglio del menu misura almeno 24 px, come chiede WCAG 2.2 AA (2.5.8)")
        void bersagli(String selettore, String proprieta) {
            String valore = SCRIVANIA.regola(selettore).orElseThrow().get(proprieta);

            assertThat(valore).as("%s %s", selettore, proprieta).isNotNull();
            assertThat(FoglioDiStile.pixel(valore)).as("%s %s", selettore, proprieta).isGreaterThanOrEqualTo(24);
        }

        @ParameterizedTest(name = "finestra di {0} px")
        @ValueSource(ints = {320, 360, 390, 768, 1024, 1440, 1920})
        @DisplayName("CA-01 Il menu entra nella finestra con un margine, dal telefono più stretto al computer")
        void larghezza(int finestra) {
            Matcher regola = LARGHEZZA.matcher(SCRIVANIA.regola(".menu-account").orElseThrow().get("--larghezza"));
            assertThat(regola.matches()).isTrue();

            double massima = FoglioDiStile.pixel(regola.group(1));
            double margine = FoglioDiStile.pixel(regola.group(2));
            double larghezza = Math.min(massima, finestra - margine);
            assertThat(larghezza).isPositive().isLessThanOrEqualTo(finestra - 8.0);
        }

        @Test
        @DisplayName("CA-01 Su uno schermo basso il pannello non esce dalla finestra: ha un'altezza massima e scorre")
        void altezza() {
            Map<String, String> pannello = SCRIVANIA.regola(".pannello-testata").orElseThrow();

            assertThat(pannello.get("max-height")).contains("100dvh");
            assertThat(pannello.get("overflow")).isEqualTo("auto");
            assertThat(pannello.get("position")).isEqualTo("fixed");
        }

        @Test
        @DisplayName("Ogni controllo del menu mostra il focus da tastiera")
        void focusVisibile() {
            assertThat(SCRIVANIA.regola(".menu-account-voce:focus-visible").orElseThrow().get("outline"))
                .contains("var(--color-focus)");
            assertThat(SCRIVANIA.regola(".menu-account-aiuto-voce:focus-visible").orElseThrow().get("outline"))
                .contains("var(--color-focus)");
            assertThat(SCRIVANIA.regola(":is(.menu-account-tema, .menu-account-aspetto):has(:focus-visible)")
                .orElseThrow().get("outline")).contains("var(--color-focus)");
        }
    }

    // supporto

    private static DocumentoHtml menuPredefinito(RuoloUtente ruolo) {
        return menu(ruolo, null, TemaInterfaccia.PREDEFINITO, AspettoInterfaccia.PREDEFINITO);
    }

    private static DocumentoHtml menu(RuoloUtente ruolo, Long fotoVersione, TemaInterfaccia tema,
                                      AspettoInterfaccia aspetto) {
        TestataAccount testata = TestataAccount.di(
            new Intestazione(ACCOUNT, "Caritas Napoli", ruolo, tema, aspetto, fotoVersione));
        return DocumentoHtml.di(rendi(Map.of("testataAccount", testata)));
    }

    private static Element pannello(DocumentoHtml menu) {
        return unico(menu.tutti("div").stream().filter(d -> "menu-account".equals(d.getAttributeValue("id"))).toList());
    }

    private static List<String> selezionati(DocumentoHtml menu, String nome) {
        return menu.tutti("input").stream()
            .filter(campo -> nome.equals(campo.getAttributeValue("name")))
            .filter(campo -> campo.hasAttribute("checked"))
            .map(campo -> campo.getAttributeValue("value"))
            .toList();
    }

    private static String nomeRuolo(RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> "Banco";
            case OPT -> "Organizzazione partner";
            case OPERATORE -> "Operatore";
        };
    }

    /** Tutti gli elementi contenuti nella radice, in ordine di documento, radice esclusa. */
    private static List<Element> interni(INestableNode radice) {
        List<Element> trovati = new ArrayList<>();
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof Element elemento) {
                trovati.add(elemento);
            }
            if (figlio instanceof INestableNode annidato) {
                trovati.addAll(interni(annidato));
            }
        }
        return trovati;
    }

    private static Element unico(List<Element> elementi) {
        assertThat(elementi).hasSize(1);
        return elementi.getFirst();
    }

    private static String rendi(Map<String, Object> variabili) {
        var servlet = new MockServletContext();
        var scambio = JakartaServletWebApplication.buildApplication(servlet)
            .buildExchange(new MockHttpServletRequest(servlet, "GET", "/banco/dashboard"),
                new MockHttpServletResponse());
        return MOTORE.process("fragments/azioni-testata", new WebContext(scambio, Locale.ITALIAN, variabili));
    }

    private static String risorsa(String percorso) {
        try (InputStream dati = MenuAccountTemplateTest.class.getClassLoader().getResourceAsStream(percorso)) {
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
