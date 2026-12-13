package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.data.Offset.offset;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;

/**
 * Test di unità della #381 sul supporto FoglioDiStile, che i test dei contrasti e delle misure usano per leggere i
 * fogli di stile.
 *
 * Coprono le correzioni chieste in review sulla PR #560: la cascata (un selettore che ricompare nello stesso
 * contesto unisce le sue dichiarazioni in ordine di sorgente, anche dentro un gruppo di selettori e fra più fogli
 * caricati dalla stessa pagina, mentre le regole dei blocchi condizionali restano nel loro contesto) e la lettura
 * senza espressioni regolari (dichiarazioni separate dai punti e virgola di primo livello, proprietà e valore
 * separati al primo due punti, blocchi incompleti scartati in tempo lineare).
 */
@Tag("task-381")
@Tag("unit")
@DisplayName("#381 Lettura dei fogli di stile per i test dei contrasti")
class FoglioDiStileTest {

    @Nested
    @DisplayName("Cascata")
    class Cascata {

        @Test
        @DisplayName("Un secondo :root che ridefinisce il testo vale per il contrasto: 1:1, non il 21:1 del primo"
            + " blocco")
        void secondoRootRidefinisceIlTesto() {
            FoglioDiStile foglio = FoglioDiStile.di("""
                :root { --color-deep: #000000; --color-ground: #ffffff; }
                .altro { color: red; }
                :root { --color-deep: #ffffff; }
                """);

            String testo = foglio.colore(TemaInterfaccia.PREDEFINITO, false, "color-deep");
            String sfondo = foglio.colore(TemaInterfaccia.PREDEFINITO, false, "color-ground");

            assertThat(testo).isEqualTo("#ffffff");
            assertThat(FoglioDiStile.contrasto(testo, sfondo)).isCloseTo(1.0, offset(0.001));
        }

        @Test
        @DisplayName("Lo stesso selettore ripetuto unisce le proprietà: le nuove si aggiungono, le ripetute prendono"
            + " l'ultimo valore")
        void selettoreRipetuto() {
            FoglioDiStile foglio = FoglioDiStile.di("""
                .pannello { color: var(--color-deep); background: var(--color-white); }
                .pannello { background: var(--color-ground); padding: 1rem; }
                """);

            assertThat(foglio.regola(".pannello")).contains(Map.of(
                "color", "var(--color-deep)",
                "background", "var(--color-ground)",
                "padding", "1rem"));
        }

        @Test
        @DisplayName("Anche il blocco di un tema si unisce se ricompare, sopra i token di :root")
        void bloccoDelTemaRipetuto() {
            FoglioDiStile foglio = FoglioDiStile.di("""
                :root { --color-primary: #111111; --color-deep: #222222; }
                :root[data-tema="BANCO_ALIMENTARE"] { --color-primary: #333333; }
                :root[data-tema="BANCO_ALIMENTARE"] { --color-primary: light-dark(#444444, #555555); }
                """);

            assertThat(foglio.colore(TemaInterfaccia.BANCO_ALIMENTARE, false, "color-primary")).isEqualTo("#444444");
            assertThat(foglio.colore(TemaInterfaccia.BANCO_ALIMENTARE, true, "color-primary")).isEqualTo("#555555");
            assertThat(foglio.colore(TemaInterfaccia.BANCO_ALIMENTARE, false, "color-deep")).isEqualTo("#222222");
            assertThat(foglio.colore(TemaInterfaccia.PINGUINI_ALLA_FRAGOLA, false, "color-primary"))
                .isEqualTo("#111111");
        }

        @Test
        @DisplayName("Le regole di un blocco condizionale restano nel loro contesto e non cambiano quelle generali")
        void bloccoCondizionale() {
            FoglioDiStile foglio = FoglioDiStile.di("""
                .menu { width: 21rem; }
                @media (max-width: 660px) {
                    .menu { width: 100vw; }
                    .altro { color: red; }
                }
                @supports (color: light-dark(red, blue)) {
                    @media print { .menu { width: auto; } }
                }
                """);

            assertThat(foglio.regola(".menu")).contains(Map.of("width", "21rem"));
            assertThat(foglio.regola(".altro")).isEmpty();
            assertThat(foglio.regola(List.of("@media (max-width: 660px)"), ".menu")).contains(Map.of("width", "100vw"));
            assertThat(foglio.regola(List.of("@supports (color: light-dark(red, blue))", "@media print"), ".menu"))
                .contains(Map.of("width", "auto"));
            assertThat(foglio.regola(List.of("@media print"), ".menu")).isEmpty();
        }

        @Test
        @DisplayName("Un gruppo di selettori vale per ognuno, ma le virgole dentro :is() e le stringhe non dividono")
        void gruppoDiSelettori() {
            FoglioDiStile foglio = FoglioDiStile.di("""
                body[data-area], body[data-area] .piede,
                .workspace-navbar { background: var(--color-white); }
                :is(.a, .b) legend, [data-x="1,2"] { color: red; }
                """);

            assertThat(foglio.regola("body[data-area]")).contains(Map.of("background", "var(--color-white)"));
            assertThat(foglio.regola("body[data-area] .piede")).contains(Map.of("background", "var(--color-white)"));
            assertThat(foglio.regola(".workspace-navbar")).contains(Map.of("background", "var(--color-white)"));
            assertThat(foglio.regola(":is(.a, .b) legend")).contains(Map.of("color", "red"));
            assertThat(foglio.regola("[data-x=\"1,2\"]")).contains(Map.of("color", "red"));
            assertThat(foglio.regola(":is(.a")).isEmpty();
        }

        @Test
        @DisplayName("Più fogli si uniscono nell'ordine di caricamento: il secondo, anche con un gruppo, vince sul"
            + " primo")
        void secondoFoglioSovrascriveIlPrimo() {
            FoglioDiStile primo = FoglioDiStile.di("""
                :root { --color-deep: #192c3a; --color-white: #ffffff; --color-ground: #f4f7f8; }
                body { color: var(--color-deep); }
                body[data-area] { background: var(--color-white); }
                body[data-area] { background: var(--color-ground); }
                """);
            FoglioDiStile secondo = FoglioDiStile.di(
                "body[data-area], .workspace-navbar { background: var(--color-deep); }");

            FoglioDiStile pagina = FoglioDiStile.unione(primo, secondo);
            String sfondoDichiarato = pagina.regola("body[data-area]").orElseThrow().get("background");
            String testo = pagina.colore(TemaInterfaccia.PREDEFINITO, false, "color-deep");
            String sfondo = pagina.colore(TemaInterfaccia.PREDEFINITO, false,
                sfondoDichiarato.substring("var(--".length(), sfondoDichiarato.length() - 1));

            assertThat(primo.regola("body[data-area]")).contains(Map.of("background", "var(--color-ground)"));
            assertThat(sfondoDichiarato).isEqualTo("var(--color-deep)");
            assertThat(FoglioDiStile.contrasto(testo, sfondo)).isCloseTo(1.0, offset(0.001));
            assertThat(FoglioDiStile.unione(secondo, primo).regola("body[data-area]"))
                .as("con l'ordine inverso vince il primo foglio")
                .contains(Map.of("background", "var(--color-ground)"));
        }

        @Test
        @DisplayName("I fogli di una pagina si leggono dal suo template, nell'ordine dei collegamenti")
        void fogliDellaPagina() {
            assertThat(FoglioDiStile.fogliDellaPagina("banco/dashboard"))
                .startsWith("/css/picus.css")
                .containsSubsequence("/css/picus.css", "/css/scrivania.css")
                .allSatisfy(foglio -> assertThat(foglio).startsWith("/css/").endsWith(".css"));
            assertThat(FoglioDiStile.fogliDellaPagina("login")).contains("/css/picus.css");
        }

        @Test
        @DisplayName("Un selettore assente non ha regola")
        void selettoreAssente() {
            assertThat(FoglioDiStile.di(".a { color: red; }").regola(".b")).isEmpty();
        }
    }

    @Nested
    @DisplayName("Dichiarazioni")
    class Dichiarazioni {

        @Test
        @DisplayName("Proprietà personalizzate, var(), light-dark() e l'ultima dichiarazione senza punto e virgola")
        void valoriDeiToken() {
            FoglioDiStile foglio = FoglioDiStile.di(":root{--color-a:#ABCDEF;--color-b : var(--color-a) ;"
                + "--color-c: light-dark( #fff , var(--color-a) )}");

            assertThat(foglio.regola(":root")).contains(Map.of(
                "--color-a", "#ABCDEF",
                "--color-b", "var(--color-a)",
                "--color-c", "light-dark( #fff , var(--color-a) )"));
            assertThat(foglio.colore(TemaInterfaccia.PREDEFINITO, false, "color-b")).isEqualTo("#abcdef");
            assertThat(foglio.colore(TemaInterfaccia.PREDEFINITO, false, "color-c")).isEqualTo("#fff");
            assertThat(foglio.colore(TemaInterfaccia.PREDEFINITO, true, "color-c")).isEqualTo("#abcdef");
        }

        @Test
        @DisplayName("Proprietà e valore si separano al primo due punti: quelli del valore restano")
        void duePuntiNelValore() {
            FoglioDiStile foglio = FoglioDiStile.di("""
                .logo { background: url(https://esempio.it/logo.svg) no-repeat; }
                .voce:hover:not(:has(:checked)) { color: var(--color-deep); }
                """);

            assertThat(foglio.regola(".logo")).contains(Map.of("background",
                "url(https://esempio.it/logo.svg) no-repeat"));
            assertThat(foglio.regola(".voce:hover:not(:has(:checked))")).contains(Map.of("color",
                "var(--color-deep)"));
        }

        @Test
        @DisplayName("Punti e virgola e graffe dentro parentesi o stringhe non spezzano la regola")
        void delimitatoriProtetti() {
            FoglioDiStile foglio = FoglioDiStile.di("""
                @font-face { font-family: "Pi;cus"; src: url(data:font/woff2;base64,AAA=) format("woff2"); }
                .icona::before { content: "{;}"; color: var(--color-deep); }
                .dopo { color: red; }
                """);

            assertThat(foglio.regola("@font-face")).contains(Map.of(
                "font-family", "\"Pi;cus\"",
                "src", "url(data:font/woff2;base64,AAA=) format(\"woff2\")"));
            assertThat(foglio.regola(".icona::before")).contains(Map.of("content", "\"{;}\"",
                "color", "var(--color-deep)"));
            assertThat(foglio.regola(".dopo")).contains(Map.of("color", "red"));
        }

        @Test
        @DisplayName("Commenti, a capo e spazi ripetuti non cambiano selettori e valori")
        void commentiESpazi() {
            FoglioDiStile foglio = FoglioDiStile.di("""
                /* intestazione { finta } */
                :is(.a,
                    .b)   legend /* nota */ {
                    color:
                        var(--color-slate-600);   /* fine */
                    margin : 0   auto ;
                }
                """);

            assertThat(foglio.regola(":is(.a, .b) legend")).contains(Map.of(
                "color", "var(--color-slate-600)",
                "margin", "0 auto"));
        }

        @Test
        @DisplayName("Un'istruzione chiusa da punto e virgola prima della regola non entra nel selettore")
        void istruzionePrimaDellaRegola() {
            FoglioDiStile foglio = FoglioDiStile.di("@import url(base.css); @charset \"utf-8\";\n.a { color: red; }");

            assertThat(foglio.regola(".a")).contains(Map.of("color", "red"));
        }

        @Test
        @DisplayName("Dichiarazioni senza proprietà o senza valore vengono ignorate")
        void dichiarazioniIncomplete() {
            FoglioDiStile foglio = FoglioDiStile.di(".a { : red; color: ; ;; background: blue; senza-due-punti }");

            assertThat(foglio.regola(".a")).contains(Map.of("background", "blue"));
        }
    }

    @Nested
    @DisplayName("Fogli malformati")
    class Malformati {

        @Test
        @DisplayName("Un blocco senza graffa di chiusura viene scartato, le regole complete restano")
        void bloccoNonChiuso() {
            FoglioDiStile foglio = FoglioDiStile.di(".a { color: red; }\n.b { color: blue;");

            assertThat(foglio.regola(".a")).contains(Map.of("color", "red"));
            assertThat(foglio.regola(".b")).isEmpty();
        }

        @Test
        @DisplayName("Una graffa di chiusura in più e un commento non chiuso non fermano la lettura")
        void delimitatoriSpaiati() {
            FoglioDiStile foglio = FoglioDiStile.di("} .a { color: red; } } .b { color: blue; } /* non chiuso .c {");

            assertThat(foglio.regola(".a")).contains(Map.of("color", "red"));
            assertThat(foglio.regola(".b")).contains(Map.of("color", "blue"));
            assertThat(foglio.regola(".c")).isEmpty();
        }

        @Test
        @DisplayName("Anche un foglio enorme di blocchi aperti e mai chiusi si legge in tempo lineare")
        void tempoLineare() {
            String aperti = ".a { color: red; ".repeat(100_000);
            String spazi = ".b " + " ".repeat(200_000) + "{ color :" + " ".repeat(200_000) + "red";

            assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
                assertThatNoException().isThrownBy(() -> FoglioDiStile.di(aperti));
                assertThat(FoglioDiStile.di(spazi).regola(".b")).isEmpty();
            });
        }
    }

    @Test
    @DisplayName("I fogli veri di PICUS si leggono: picus.css ha :root e scrivania.css il menu dell'account")
    void fogliVeri() {
        assertThat(FoglioDiStile.risorsa("/css/picus.css").regola(":root"))
            .hasValueSatisfying(token -> assertThat(token).containsKeys("--color-deep", "--color-primary"));
        assertThat(FoglioDiStile.risorsa("/css/scrivania.css").regola(".menu-account"))
            .hasValueSatisfying(regola -> assertThat(regola).containsKey("--larghezza"));
    }
}
