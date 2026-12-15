package it.unina.picus.comunicazioni.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Testo delle comunicazioni nei due formati: il testo semplice di prima della barra e dei promemoria, letto come allora,
 * e il Markdown della barra di formattazione reso come HTML sicuro; per entrambi l'anteprima degli elenchi.
 */
@Tag("unit")
@Tag("task-584")
@DisplayName("Testo della comunicazione")
class TestoComunicazioneTest {

    @Nested
    @DisplayName("Testo semplice: comunicazioni scritte prima della barra e promemoria")
    class TestoSemplice {

        @Test
        @DisplayName("Le righe vuote dividono i paragrafi; gli a capo singoli restano nel paragrafo, come prima")
        void paragrafi() {
            String testo = "  Primo paragrafo\ncon un a capo.\r\n \r\nSecondo.\n\n\n\nTerzo.\n\n";

            assertThat(semplice(testo)).isEqualTo(
                    "<p>Primo paragrafo\ncon un a capo.</p>\n<p>Secondo.</p>\n<p>Terzo.</p>\n");
        }

        @ParameterizedTest(name = "«{0}»")
        @NullAndEmptySource
        @ValueSource(strings = {" \n \n ", "\t"})
        @DisplayName("Un testo vuoto o di soli spazi non produce paragrafi, in nessun formato")
        void testoVuoto(String testo) {
            for (FormatoTesto formato : FormatoTesto.values()) {
                assertThat(TestoComunicazione.html(testo, formato)).isEmpty();
                assertThat(TestoComunicazione.anteprima(testo, formato)).isEmpty();
            }
        }

        @Test
        @DisplayName("Un tag scritto nel testo resta testo, come prima")
        void htmlScrittoNelTesto() {
            String testo = "Ciao <script>alert(1)</script> <b>a tutti</b>\n\n<div onclick=\"x('y')\">blocco</div>";

            String html = semplice(testo);

            assertThat(html).doesNotContain("<script", "<b>", "<div")
                    .contains("&lt;script&gt;alert(1)&lt;/script&gt;", "&lt;b&gt;a tutti&lt;/b&gt;",
                            "&lt;div onclick=&quot;x(&#39;y&#39;)&quot;&gt;blocco&lt;/div&gt;");
        }

        @Test
        @DisplayName("Numeri, definizioni e altri segni del Markdown restano come sono scritti, anche nell'anteprima")
        void segniComeScritti() {
            assertThat(semplice(TURNI)).isEqualTo("<p>1. Napoli\n3. Portici</p>\n<p>[Turno]: 15:00 **sabato**</p>\n");
            assertThat(TestoComunicazione.anteprima(TURNI, FormatoTesto.TESTO))
                    .isEqualTo("1. Napoli 3. Portici [Turno]: 15:00 **sabato**");
        }
    }

    @Nested
    @DisplayName("Formattazione della barra")
    class Formattazione {

        @Test
        @DisplayName("Grassetto, corsivo e codice")
        void inRiga() {
            assertThat(markdown("**Entro** _venerdì_ il `modulo`"))
                    .isEqualTo("<p><strong>Entro</strong> <em>venerdì</em> il <code>modulo</code></p>\n");
        }

        @Test
        @DisplayName("Il titolo scende di un livello, sotto l'oggetto della pagina, e non oltre h6")
        void titoli() {
            assertThat(markdown("# Uno\n\n### Tre\n\n###### Sei"))
                    .isEqualTo("<h2>Uno</h2>\n<h4>Tre</h4>\n<h6>Sei</h6>\n");
        }

        @Test
        @DisplayName("Citazione, elenco puntato, elenco numerato ed elenco di cose da fare")
        void blocchi() {
            String html = markdown("> Nota del Banco\n\n- pane\n- latte\n\n1. primo\n2. secondo\n\n"
                    + "- [ ] da portare\n- [x] portato");

            assertThat(html).contains("<blockquote>\n<p>Nota del Banco</p>\n</blockquote>",
                    "<ul>\n<li>pane</li>\n<li>latte</li>\n</ul>", "<ol>\n<li>primo</li>\n<li>secondo</li>\n</ol>",
                    "<li><input type=\"checkbox\" disabled=\"\"> da portare</li>",
                    "<li><input type=\"checkbox\" disabled=\"\" checked=\"\"> portato</li>");
        }

        @Test
        @DisplayName("Un blocco di codice resta testo, anche se contiene HTML")
        void bloccoDiCodice() {
            assertThat(markdown("```\n<img src=x onerror=alert(1)>\n```"))
                    .isEqualTo("<pre><code>&lt;img src=x onerror=alert(1)&gt;\n</code></pre>\n");
        }

        @Test
        @DisplayName("I collegamenti si aprono in un'altra scheda, senza riferimento a PICUS")
        void collegamento() {
            assertThat(markdown("[Il modulo](https://example.org/modulo?a=1&b=2)"))
                    .matches(paragrafoCon(collegamentoEsterno("https://example.org/modulo?a=1&amp;b=2", "Il modulo")));
        }

        @Test
        @DisplayName("Indirizzi e email scritti per intero diventano collegamenti")
        void collegamentiAutomatici() {
            String html = markdown("Scrivete a banco@example.org o visitate https://example.org");

            assertThat(html).matches(paragrafoCon("Scrivete a " + collegamentoEsterno("mailto:banco@example.org",
                    "banco@example.org") + " o visitate " + collegamentoEsterno("https://example.org", "https://example.org")));
        }
    }

    @Nested
    @DisplayName("Niente sparisce in silenzio")
    class NienteSparisce {

        @Test
        @DisplayName("Lo stesso testo in Markdown diventa un elenco numerato e la definizione resta scritta")
        void dueFormati() {
            assertThat(markdown(TURNI)).isEqualTo("<ol>\n<li>Napoli</li>\n<li>Portici</li>\n</ol>\n"
                    + "<p>[Turno]: 15:00 <strong>sabato</strong></p>\n");
        }

        @Test
        @DisplayName("Una definizione di riferimento resta la riga scritta, anche in una citazione o su due righe,"
                + " e il riferimento che la usa resta un collegamento")
        void definizioni() {
            assertThat(markdown("[Turno]: 15:00")).isEqualTo("<p>[Turno]: 15:00</p>\n");
            assertThat(markdown("> [Ritiro]: sabato"))
                    .isEqualTo("<blockquote>\n<p>[Ritiro]: sabato</p>\n</blockquote>\n");
            assertThat(markdown("[modulo]: https://banco.example/m\n'Modulo'\n\nCompila il [modulo]."))
                    .startsWith("<p>[modulo]: https://banco.example/m<br>\n'Modulo'</p>\n<p>Compila il <a ")
                    .contains(">modulo</a>.</p>");
        }

        @Test
        @DisplayName("Un collegamento senza testo mostra il suo indirizzo, senza «mailto:»")
        void collegamentoSenzaTesto() {
            String indirizzo = "https://picus.test/ritiro";
            assertThat(markdown("[](" + indirizzo + ")")).matches(paragrafoCon(collegamentoEsterno(indirizzo, indirizzo)));
            assertThat(markdown("Scrivi a [ ](mailto:banco@example.org)"))
                    .matches(paragrafoCon("Scrivi a " + collegamentoEsterno("mailto:banco@example.org",
                            " banco@example.org")));
        }

        @ParameterizedTest(name = "«{0}»")
        @ValueSource(strings = {"---", "&nbsp;", "#", "> ", "-", "[]()", "![](javascript:alert(1))", "\u200B",
                "***\n\n- \n\n&#32;"})
        @DisplayName("Un testo che formattato non mostra niente non è leggibile")
        void nonLeggibile(String testo) {
            assertThat(TestoComunicazione.leggibile(testo)).isFalse();
        }

        @ParameterizedTest(name = "«{0}»")
        @ValueSource(strings = {"x", "[Turno]: 15:00", "[](https://picus.test)", "[](url)", "`a`", "- [ ] pane",
                "![Logo](javascript:alert(1))"})
        @DisplayName("Basta un carattere visibile perché il testo sia leggibile")
        void leggibile(String testo) {
            assertThat(TestoComunicazione.leggibile(testo)).isTrue();
        }
    }

    @Nested
    @DisplayName("Collegamenti e immagini non ammessi")
    class Sicurezza {

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"javascript:alert(1)", "JAVASCRIPT:alert(1)", "data:text/html,<b>x</b>",
                "vbscript:x", "/relativo", "//altro.example.org", "ftp://example.org", "https:", "mailto:"})
        @DisplayName("Un collegamento con un indirizzo non ammesso lascia solo il suo testo")
        void indirizzoNonAmmesso(String indirizzo) {
            String html = markdown("[clicca **qui**](" + indirizzo + ")");

            assertThat(html).isEqualTo("<p>clicca <strong>qui</strong></p>\n").doesNotContain("href");
        }

        @Test
        @DisplayName("L'anteprima dice quali collegamenti restano testo: «url» lasciato dalla barra, indirizzi senza"
                + " https://; il testo vuoto lascia l'indirizzo scritto")
        void collegamentiNonValidi() {
            TestoComunicazione.Resa resa = TestoComunicazione.rendi("Vedi [il **sito**](url), [orari](www.banco.it),"
                    + " [](modulo.pdf), [buono](https://banco.example) e https://banco.example/altro");

            assertThat(resa.collegamentiNonValidi()).containsExactly("il sito", "orari", "modulo.pdf");
            assertThat(resa.html()).isEqualTo(markdown("Vedi [il **sito**](url), [orari](www.banco.it),"
                    + " [](modulo.pdf), [buono](https://banco.example) e https://banco.example/altro"));
            assertThat(TestoComunicazione.rendi("[buono](https://banco.example)").collegamentiNonValidi()).isEmpty();
            assertThat(TestoComunicazione.rendi(" ")).isEqualTo(new TestoComunicazione.Resa("", List.of()));
        }

        @Test
        @DisplayName("Un indirizzo senza host o con una porta non valida resta testo e l'anteprima lo segnala;"
                + " quello con host, porta, percorso e query resta un collegamento")
        void hostEPortaNonValidi() {
            String testo = "[Turno](https://:443), [Porta](https://picus.test:abc/ritiro) e"
                    + " [Modulo](https://picus.test:8443/moduli/ritiro?giorno=sabato)";

            TestoComunicazione.Resa resa = TestoComunicazione.rendi(testo);

            assertThat(resa.collegamentiNonValidi()).containsExactly("Turno", "Porta");
            assertThat(resa.html()).startsWith("<p>Turno, Porta e <a").doesNotContain("https://:443")
                    .doesNotContain("picus.test:abc")
                    .containsPattern(collegamentoEsterno("https://picus.test:8443/moduli/ritiro?giorno=sabato",
                            "Modulo"));
        }

        @Test
        @DisplayName("Un'immagine diventa un collegamento all'indirizzo, con il suo testo alternativo")
        void immagine() {
            assertThat(markdown("![Locandina](https://example.org/l.png)"))
                    .matches(paragrafoCon(collegamentoEsterno("https://example.org/l.png", "Locandina")));
            assertThat(markdown("![](https://example.org/l.png)"))
                    .matches(paragrafoCon(collegamentoEsterno("https://example.org/l.png", "https://example.org/l.png")));
        }

        @Test
        @DisplayName("Un'immagine non ammessa o dentro un collegamento lascia solo il testo alternativo")
        void immagineSenzaCollegamento() {
            assertThat(markdown("![x](javascript:alert(1))")).isEqualTo("<p>x</p>\n");
            assertThat(markdown("[![Logo](https://example.org/l.png)](https://example.org)"))
                    .matches(paragrafoCon(collegamentoEsterno("https://example.org", "Logo")));
        }

        @Test
        @DisplayName("Un testo con migliaia di livelli annidati si rende senza esaurire la pila")
        void annidamentoProfondo() {
            String citazioni = ">".repeat(5_000) + " fondo";
            String elenchi = "- ".repeat(3_000) + "fondo";
            String enfasi = "*".repeat(4_000) + "x" + "*".repeat(4_000);
            String parentesi = "[".repeat(3_000) + "x" + "](https://example.org)".repeat(3_000);

            for (String testo : new String[] {citazioni, elenchi, enfasi, parentesi}) {
                assertThatCode(() -> markdown(testo)).doesNotThrowAnyException();
                assertThatCode(() -> TestoComunicazione.anteprima(testo, FormatoTesto.MARKDOWN))
                        .doesNotThrowAnyException();
            }
            assertThat(markdown(citazioni)).contains("fondo");
            assertThat(TestoComunicazione.anteprima(elenchi, FormatoTesto.MARKDOWN)).endsWith("fondo");
        }
    }

    @Nested
    @DisplayName("Anteprima negli elenchi")
    class Anteprima {

        @Test
        @DisplayName("Toglie i segni della formattazione e mette tutto su una riga")
        void senzaSegni() {
            String testo = "### Raccolta\n\n**Entro** _venerdì_ consegnate il [modulo](https://example.org).\n\n"
                    + "- [ ] pane\n- latte\n\n> nota\n\n`codice`";

            assertThat(TestoComunicazione.anteprima(testo, FormatoTesto.MARKDOWN))
                    .isEqualTo("Raccolta Entro venerdì consegnate il modulo. pane latte nota codice");
        }

        @Test
        @DisplayName("Un testo senza segni resta com'è, con gli a capo diventati spazi")
        void testoSemplice() {
            assertThat(TestoComunicazione.anteprima("Primo\nsecondo.\n\nTerzo <b>.", FormatoTesto.MARKDOWN))
                    .isEqualTo("Primo secondo. Terzo <b>.");
        }

        @Test
        @DisplayName("Lo stesso testo dà l'anteprima del formato in cui è stato scritto")
        void dueFormati() {
            assertThat(TestoComunicazione.anteprima(TURNI, FormatoTesto.MARKDOWN))
                    .isEqualTo("Napoli Portici [Turno]: 15:00 sabato");
        }
    }

    /** Righe che in Markdown cambiano: un elenco numerato che riparte, una definizione di riferimento, un grassetto. */
    private static final String TURNI = "1. Napoli\n3. Portici\n\n[Turno]: 15:00 **sabato**";

    private static String markdown(String testo) {
        return TestoComunicazione.html(testo, FormatoTesto.MARKDOWN);
    }

    private static String semplice(String testo) {
        return TestoComunicazione.html(testo, FormatoTesto.TESTO);
    }

    /** {@return un paragrafo che contiene solo il frammento indicato, come espressione regolare} */
    private static String paragrafoCon(String frammento) {
        return "<p>" + frammento + "</p>\n";
    }

    /**
     * {@return l'espressione regolare di un collegamento che si apre in un'altra scheda}: l'ordine degli attributi non
     * conta.
     */
    private static String collegamentoEsterno(String indirizzo, String testo) {
        return "<a(?=[^>]* href=\"" + Pattern.quote(indirizzo) + "\")(?=[^>]* target=\"_blank\")"
                + "(?=[^>]* rel=\"noopener noreferrer\")(?: [a-z]+=\"[^\"]*\"){3}>" + Pattern.quote(testo) + "</a>";
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource({
            "https://example.org, true", "HTTP://example.org, true", "mailto:banco@example.org, true",
            "javascript:alert(1), false", "https:, false", "'', false", "/pagina, false",
            "https://picus.test:8443/moduli/ritiro?giorno=sabato#orari, true", "http://192.168.1.1, true",
            "https://[::1]:8080/x, true", "https://bücher.de, true", "https://picus.test:/x, true",
            "https://utente@picus.test, true", "https://picus.test., true", "HTTPS://Picus.Test:65535, true",
            "https://:443, false", "https://picus.test:abc/ritiro, false", "https://, false",
            "https:///pagina, false", "https://picus.test:0, false", "https://picus.test:65536, false",
            "https://picus.test:000443, false", "https://-picus.test, false", "https://picus..test, false",
            "https://300.1.1.1, false", "https://[zz::1], false", "https://[::1, false",
            "https://picus test, false", "https://utente@:443, false", "mailto:, false"})
    @DisplayName("Indirizzi ammessi nei collegamenti: http e https solo con un host valido e una porta da 1 a 65535")
    void indirizzoAmmesso(String indirizzo, boolean ammesso) {
        assertThat(TestoComunicazione.indirizzoAmmesso(indirizzo)).isEqualTo(ammesso);
    }
}
