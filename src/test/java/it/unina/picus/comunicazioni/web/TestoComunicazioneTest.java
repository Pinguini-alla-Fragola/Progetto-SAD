package it.unina.picus.comunicazioni.web;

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

/** Testo delle comunicazioni: Markdown della barra di formattazione reso come HTML sicuro e come anteprima. */
@Tag("unit")
@DisplayName("Testo della comunicazione")
class TestoComunicazioneTest {

    @Nested
    @DisplayName("Comunicazioni scritte prima della barra, in testo semplice")
    class TestoSemplice {

        @Test
        @DisplayName("Le righe vuote dividono i paragrafi; gli a capo singoli restano a capo nel paragrafo")
        void paragrafi() {
            String testo = "  Primo paragrafo\ncon un a capo.\r\n \r\nSecondo.\n\n\n\nTerzo.\n\n";

            assertThat(TestoComunicazione.html(testo)).isEqualTo(
                    "<p>Primo paragrafo<br>\ncon un a capo.</p>\n<p>Secondo.</p>\n<p>Terzo.</p>\n");
        }

        @ParameterizedTest(name = "«{0}»")
        @NullAndEmptySource
        @ValueSource(strings = {" \n \n ", "\t"})
        @DisplayName("Un testo vuoto o di soli spazi non produce paragrafi")
        void testoVuoto(String testo) {
            assertThat(TestoComunicazione.html(testo)).isEmpty();
            assertThat(TestoComunicazione.anteprima(testo)).isEmpty();
        }

        @Test
        @DisplayName("Un tag scritto nel testo resta testo, come prima")
        void htmlScrittoNelTesto() {
            String testo = "Ciao <script>alert(1)</script> <b>a tutti</b>\n\n<div onclick=\"x()\">blocco</div>";

            String html = TestoComunicazione.html(testo);

            assertThat(html).doesNotContain("<script", "<b>", "<div")
                    .contains("&lt;script&gt;alert(1)&lt;/script&gt;", "&lt;b&gt;a tutti&lt;/b&gt;",
                            "&lt;div onclick=&quot;x()&quot;&gt;blocco&lt;/div&gt;");
        }
    }

    @Nested
    @DisplayName("Formattazione della barra")
    class Formattazione {

        @Test
        @DisplayName("Grassetto, corsivo e codice")
        void inRiga() {
            assertThat(TestoComunicazione.html("**Entro** _venerdì_ il `modulo`"))
                    .isEqualTo("<p><strong>Entro</strong> <em>venerdì</em> il <code>modulo</code></p>\n");
        }

        @Test
        @DisplayName("Il titolo scende di un livello, sotto l'oggetto della pagina, e non oltre h6")
        void titoli() {
            assertThat(TestoComunicazione.html("# Uno\n\n### Tre\n\n###### Sei"))
                    .isEqualTo("<h2>Uno</h2>\n<h4>Tre</h4>\n<h6>Sei</h6>\n");
        }

        @Test
        @DisplayName("Citazione, elenco puntato, elenco numerato ed elenco di cose da fare")
        void blocchi() {
            String html = TestoComunicazione.html("> Nota del Banco\n\n- pane\n- latte\n\n1. primo\n2. secondo\n\n"
                    + "- [ ] da portare\n- [x] portato");

            assertThat(html).contains("<blockquote>\n<p>Nota del Banco</p>\n</blockquote>",
                    "<ul>\n<li>pane</li>\n<li>latte</li>\n</ul>", "<ol>\n<li>primo</li>\n<li>secondo</li>\n</ol>",
                    "<li><input type=\"checkbox\" disabled=\"\"> da portare</li>",
                    "<li><input type=\"checkbox\" disabled=\"\" checked=\"\"> portato</li>");
        }

        @Test
        @DisplayName("Un blocco di codice resta testo, anche se contiene HTML")
        void bloccoDiCodice() {
            assertThat(TestoComunicazione.html("```\n<img src=x onerror=alert(1)>\n```"))
                    .isEqualTo("<pre><code>&lt;img src=x onerror=alert(1)&gt;\n</code></pre>\n");
        }

        @Test
        @DisplayName("I collegamenti si aprono in un'altra scheda, senza riferimento a PICUS")
        void collegamento() {
            assertThat(TestoComunicazione.html("[Il modulo](https://example.org/modulo?a=1&b=2)"))
                    .matches(paragrafoCon(collegamentoEsterno("https://example.org/modulo?a=1&amp;b=2", "Il modulo")));
        }

        @Test
        @DisplayName("Indirizzi e email scritti per intero diventano collegamenti")
        void collegamentiAutomatici() {
            String html = TestoComunicazione.html("Scrivete a banco@example.org o visitate https://example.org");

            assertThat(html).matches(paragrafoCon("Scrivete a " + collegamentoEsterno("mailto:banco@example.org",
                    "banco@example.org") + " o visitate " + collegamentoEsterno("https://example.org", "https://example.org")));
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
            String html = TestoComunicazione.html("[clicca **qui**](" + indirizzo + ")");

            assertThat(html).isEqualTo("<p>clicca <strong>qui</strong></p>\n").doesNotContain("href");
        }

        @Test
        @DisplayName("L'anteprima dice quali collegamenti restano testo: «url» lasciato dalla barra, indirizzi senza"
                + " https://; il testo vuoto lascia l'indirizzo scritto")
        void collegamentiNonValidi() {
            TestoComunicazione.Resa resa = TestoComunicazione.rendi("Vedi [il **sito**](url), [orari](www.banco.it),"
                    + " [](modulo.pdf), [buono](https://banco.example) e https://banco.example/altro");

            assertThat(resa.collegamentiNonValidi()).containsExactly("il sito", "orari", "modulo.pdf");
            assertThat(resa.html()).isEqualTo(TestoComunicazione.html("Vedi [il **sito**](url), [orari](www.banco.it),"
                    + " [](modulo.pdf), [buono](https://banco.example) e https://banco.example/altro"));
            assertThat(TestoComunicazione.rendi("[buono](https://banco.example)").collegamentiNonValidi()).isEmpty();
            assertThat(TestoComunicazione.rendi(" ")).isEqualTo(new TestoComunicazione.Resa("", List.of()));
        }

        @Test
        @DisplayName("Un'immagine diventa un collegamento all'indirizzo, con il suo testo alternativo")
        void immagine() {
            assertThat(TestoComunicazione.html("![Locandina](https://example.org/l.png)"))
                    .matches(paragrafoCon(collegamentoEsterno("https://example.org/l.png", "Locandina")));
            assertThat(TestoComunicazione.html("![](https://example.org/l.png)"))
                    .matches(paragrafoCon(collegamentoEsterno("https://example.org/l.png", "https://example.org/l.png")));
        }

        @Test
        @DisplayName("Un'immagine non ammessa o dentro un collegamento lascia solo il testo alternativo")
        void immagineSenzaCollegamento() {
            assertThat(TestoComunicazione.html("![x](javascript:alert(1))")).isEqualTo("<p>x</p>\n");
            assertThat(TestoComunicazione.html("[![Logo](https://example.org/l.png)](https://example.org)"))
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
                assertThatCode(() -> TestoComunicazione.html(testo)).doesNotThrowAnyException();
                assertThatCode(() -> TestoComunicazione.anteprima(testo)).doesNotThrowAnyException();
            }
            assertThat(TestoComunicazione.html(citazioni)).contains("fondo");
            assertThat(TestoComunicazione.anteprima(elenchi)).endsWith("fondo");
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

            assertThat(TestoComunicazione.anteprima(testo))
                    .isEqualTo("Raccolta Entro venerdì consegnate il modulo. pane latte nota codice");
        }

        @Test
        @DisplayName("Un testo semplice resta com'è, con gli a capo diventati spazi")
        void testoSemplice() {
            assertThat(TestoComunicazione.anteprima("Primo\nsecondo.\n\nTerzo <b>."))
                    .isEqualTo("Primo secondo. Terzo <b>.");
        }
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
            "javascript:alert(1), false", "https:, false", "'', false", "/pagina, false"})
    @DisplayName("Indirizzi ammessi nei collegamenti")
    void indirizzoAmmesso(String indirizzo, boolean ammesso) {
        assertThat(TestoComunicazione.indirizzoAmmesso(indirizzo)).isEqualTo(ammesso);
    }
}
