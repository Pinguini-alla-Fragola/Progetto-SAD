package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;

/**
 * Test di unità della #381 sui contrasti WCAG 2.2 AA di ogni tema (story #378, criterio 5; criterio di completamento
 * 3 della #381) e sul legame fra gli elenchi del sistema e i fogli di stile.
 *
 * I colori si leggono dal foglio picus.css servito dall'applicazione, risolvendo var() e light-dark() come il
 * browser per ogni combinazione di tema e aspetto: Chiaro e Scuro direttamente, Automatico perché vale l'uno o
 * l'altro secondo il dispositivo e quindi deve superare entrambe le prove. Le coppie di testo e sfondo sono quelle
 * del menu dell'account in scrivania.css e quelle di base delle pagine in picus.css. Ogni coppia indica il selettore
 * e la proprietà da cui prende i due colori, e un test verifica che i fogli dichiarino ancora proprio quei token:
 * se una regola passa a un altro colore, la coppia va aggiornata invece di continuare a misurare quella vecchia.
 * Soglie: 4.5:1 per il testo normale (criterio 1.4.3) e 3:1 per bordi, contorni del focus e icone (criterio 1.4.11).
 *
 * Restano fuori gli sfondi al passaggio del puntatore calcolati con color-mix() (voci del menu, voci di Aiuto e
 * temi), che FoglioDiStile non risolve: mescolano il colore principale al 6-10% con lo sfondo del pannello.
 *
 * Il test fallisce, con il tema, l'aspetto e la coppia sotto soglia, se un colore nuovo o modificato abbassa il
 * contrasto, o se un tema aggiunto all'elenco non ha i suoi colori nei fogli di stile.
 */
@Tag("task-381")
@Tag("unit")
@DisplayName("#381 Contrasti AA dei temi")
class ContrastiTemiTest {

    private static final FoglioDiStile PICUS = FoglioDiStile.risorsa("/css/picus.css");
    private static final FoglioDiStile SCRIVANIA = FoglioDiStile.risorsa("/css/scrivania.css");

    private static final double TESTO = 4.5;
    private static final double NON_TESTO = 3.0;

    /** Un colore come lo dichiara il foglio: in quale regola, in quale proprietà e con quale token. */
    private record Uso(String nomeFoglio, FoglioDiStile foglio, String selettore, String proprieta, String token) {}

    /** Coppia da verificare: dove compare, colore del primo piano, colore dello sfondo e soglia. */
    private record Coppia(String dove, Uso primoPiano, Uso sfondo, double soglia) {}

    private static Uso picus(String selettore, String proprieta, String token) {
        return new Uso("picus.css", PICUS, selettore, proprieta, token);
    }

    private static Uso scrivania(String selettore, String proprieta, String token) {
        return new Uso("scrivania.css", SCRIVANIA, selettore, proprieta, token);
    }

    private static final Uso PANNELLO = scrivania(".pannello-testata", "background", "color-raised");
    private static final Uso SEGMENTI = scrivania(".menu-account-segmenti", "background", "color-slate-100");
    private static final Uso PAGINA_AREA = picus("body[data-area]", "background", "color-white");

    private static final List<Coppia> COPPIE = List.of(
        // menu dell'account
        new Coppia("voci del menu", scrivania(".menu-account-voce", "color", "color-deep"), PANNELLO, TESTO),
        new Coppia("nome dell'account e nomi dei temi",
            scrivania(".pannello-testata", "color", "color-deep"),
            scrivania(".menu-account-tema", "background", "color-raised"), TESTO),
        new Coppia("ruolo sotto il nome",
            scrivania(".menu-account-chi strong + span", "color", "color-slate-600"), PANNELLO, TESTO),
        new Coppia("titoli Tema e Aspetto",
            scrivania(":is(.menu-account-temi, .menu-account-aspetti) legend", "color", "color-slate-600"),
            PANNELLO, TESTO),
        new Coppia("aspetti non scelti",
            scrivania(".menu-account-aspetto", "color", "color-slate-700"), SEGMENTI, TESTO),
        new Coppia("aspetto non scelto al passaggio del puntatore",
            scrivania(".menu-account-aspetto:hover:not(:has(:checked))", "color", "color-deep"), SEGMENTI, TESTO),
        new Coppia("aspetto scelto",
            scrivania(".menu-account-aspetto:has(:checked)", "color", "color-deep"),
            scrivania(".menu-account-aspetto:has(:checked)", "background", "color-raised"), TESTO),
        new Coppia("voci di Aiuto non ancora pubblicate",
            scrivania(".menu-account-aiuto li", "color", "color-slate-700"), PANNELLO, TESTO),
        new Coppia("voci di Aiuto pubblicate",
            scrivania(".menu-account-aiuto-voce", "color", "color-deep"), PANNELLO, TESTO),
        new Coppia("etichetta «In arrivo»",
            picus(".badge-anteprima", "color", "color-warning"),
            picus(".badge-anteprima", "background", "color-warning-bg"), TESTO),
        new Coppia("motivo di un tema non salvato o di un'uscita non riuscita",
            scrivania(".menu-account-esito", "color", "color-danger"), PANNELLO, TESTO),
        new Coppia("Esci mentre l'uscita è in corso",
            scrivania(".menu-account-voce:disabled", "color", "color-slate-600"), PANNELLO, TESTO),
        new Coppia("iniziali nel cerchio",
            scrivania(".account-cerchio", "color", "color-paper"),
            scrivania(".account-cerchio", "background", "color-primary"), TESTO),
        new Coppia("iniziali nel cerchio al passaggio del puntatore",
            scrivania(".account-cerchio", "color", "color-paper"),
            scrivania(".testata-pulsante.account-cerchio:hover", "background", "color-deep"), TESTO),
        new Coppia("icone delle voci del menu",
            scrivania(".menu-account-voce .icon", "color", "color-slate-600"), PANNELLO, NON_TESTO),
        new Coppia("contorno del focus nel menu",
            scrivania(".menu-account-voce:focus-visible", "outline", "color-focus"), PANNELLO, NON_TESTO),
        new Coppia("bordo del tema scelto",
            scrivania(".menu-account-tema:has(:checked)", "border-color", "color-primary"),
            scrivania(".menu-account-tema", "background", "color-raised"), NON_TESTO),
        new Coppia("icone dei pulsanti della testata",
            scrivania(".testata-pulsante", "color", "color-primary"), PAGINA_AREA, NON_TESTO),
        new Coppia("icone dei pulsanti della testata al passaggio del puntatore",
            scrivania(".testata-pulsante", "color", "color-primary"),
            scrivania(".testata-pulsante:hover", "background", "color-mist"), NON_TESTO),
        // pagine
        new Coppia("testo delle pagine dell'area riservata", picus("body", "color", "color-deep"), PAGINA_AREA, TESTO),
        new Coppia("testo delle pagine pubbliche, come l'accesso",
            picus("body", "color", "color-deep"), picus("body", "background", "color-ground"), TESTO),
        new Coppia("collegamenti nell'area riservata", picus("a", "color", "color-primary"), PAGINA_AREA, TESTO),
        new Coppia("pulsanti principali",
            picus(".btn-primary", "color", "color-white"), picus(".btn-primary", "background", "color-primary"), TESTO),
        new Coppia("pulsanti secondari",
            picus(".btn-secondary", "color", "color-primary"), picus(".btn-secondary", "background", "color-white"),
            TESTO),
        new Coppia("avvisi di errore",
            picus(".alert-danger", "color", "color-danger"), picus(".alert-danger", "background", "color-danger-bg"),
            TESTO),
        new Coppia("avvisi di esito positivo",
            picus(".alert-success", "color", "color-deep"), picus(".alert-success", "background", "color-success-bg"),
            TESTO),
        new Coppia("voci del menu laterale",
            scrivania(".menu-laterale", "color", "color-on-chrome"),
            scrivania(".menu-laterale", "background", "color-chrome"), TESTO),
        new Coppia("contorno del focus nelle pagine",
            picus(":focus-visible", "outline", "color-focus"), PAGINA_AREA, NON_TESTO));

    static Stream<Arguments> combinazioni() {
        List<Arguments> casi = new ArrayList<>();
        for (TemaInterfaccia tema : TemaInterfaccia.values()) {
            for (boolean scuro : new boolean[] {false, true}) {
                casi.add(Arguments.of(tema, scuro ? "scuro" : "chiaro", scuro));
            }
        }
        return casi.stream();
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("combinazioni")
    @DisplayName("CA-05 Ogni coppia di testo e controlli supera la soglia AA con ogni tema, in chiaro e in scuro")
    void contrastiAA(TemaInterfaccia tema, String nomeAspetto, boolean scuro) {
        List<String> sottoSoglia = new ArrayList<>();
        for (Coppia coppia : COPPIE) {
            String primoPiano = PICUS.colore(tema, scuro, coppia.primoPiano().token());
            String sfondo = PICUS.colore(tema, scuro, coppia.sfondo().token());
            double rapporto = FoglioDiStile.contrasto(primoPiano, sfondo);
            if (rapporto < coppia.soglia()) {
                sottoSoglia.add(String.format("%s (%s %s su %s %s): %.2f:1, serve %.1f:1", coppia.dove(),
                    coppia.primoPiano().token(), primoPiano, coppia.sfondo().token(), sfondo, rapporto,
                    coppia.soglia()));
            }
        }

        assertThat(sottoSoglia).as("coppie sotto soglia con %s %s", tema, nomeAspetto).isEmpty();
    }

    @Test
    @DisplayName("CA-05 Ogni coppia misurata è quella che i fogli dichiarano: stesso selettore, proprietà e token")
    void coppieLegateAiSelettori() {
        List<String> scollegate = new ArrayList<>();
        for (Coppia coppia : COPPIE) {
            for (Uso uso : List.of(coppia.primoPiano(), coppia.sfondo())) {
                String valore = uso.foglio().regola(uso.selettore()).map(r -> r.get(uso.proprieta())).orElse(null);
                if (valore == null || !valore.contains("var(--" + uso.token() + ")")) {
                    scollegate.add(String.format("%s: in %s «%s» %s vale %s, la coppia misura %s", coppia.dove(),
                        uso.nomeFoglio(), uso.selettore(), uso.proprieta(), valore, uso.token()));
                }
            }
        }

        assertThat(scollegate).as("coppie non più dichiarate così dai fogli di stile").isEmpty();
    }

    @Test
    @DisplayName("Il calcolo del contrasto rispetta i valori di riferimento di WCAG")
    void calcoloDiRiferimento() {
        assertThat(FoglioDiStile.contrasto("#000000", "#ffffff")).isCloseTo(21.0, offset(0.01));
        assertThat(FoglioDiStile.contrasto("#fff", "#fff")).isCloseTo(1.0, offset(0.001));
        assertThat(FoglioDiStile.contrasto("#767676", "#ffffff")).isCloseTo(4.54, offset(0.01));
        assertThat(FoglioDiStile.contrasto("#777777", "#ffffff")).isLessThan(TESTO);
    }

    @Test
    @DisplayName("I due temi hanno davvero colori diversi: il tema scelto cambia l'interfaccia")
    void temiDistinti() {
        for (boolean scuro : new boolean[] {false, true}) {
            assertThat(PICUS.colore(TemaInterfaccia.BANCO_ALIMENTARE, scuro, "color-primary"))
                .isNotEqualTo(PICUS.colore(TemaInterfaccia.PINGUINI_ALLA_FRAGOLA, scuro, "color-primary"));
        }
    }

    @Test
    @DisplayName("Chiaro e scuro hanno davvero colori diversi per lo sfondo e il testo")
    void aspettiDistinti() {
        for (TemaInterfaccia tema : TemaInterfaccia.values()) {
            assertThat(PICUS.colore(tema, true, "color-ground")).as(tema.name())
                .isNotEqualTo(PICUS.colore(tema, false, "color-ground"));
            assertThat(PICUS.colore(tema, true, "color-deep")).as(tema.name())
                .isNotEqualTo(PICUS.colore(tema, false, "color-deep"));
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(TemaInterfaccia.class)
    @DisplayName("Ogni tema dell'elenco ha i suoi colori nel foglio e i campioni mostrati nel menu")
    void ogniTemaHaIColori(TemaInterfaccia tema) {
        assertThat(PICUS.regola(FoglioDiStile.bloccoDelTema(tema))).as("blocco dei colori di %s", tema).isPresent();
        for (int campione = 1; campione <= 3; campione++) {
            String selettore = ".tema-campioni[data-campioni=\"" + tema.name() + "\"] i:nth-child(" + campione + ")";
            assertThat(SCRIVANIA.regola(selettore)).as(selettore).hasValueSatisfying(
                dichiarazioni -> assertThat(dichiarazioni).containsKey("background"));
        }
    }

    @Test
    @DisplayName("Nessun blocco di colori per un tema che l'elenco non prevede")
    void nessunTemaOrfano() {
        List<String> previsti = Arrays.stream(TemaInterfaccia.values()).map(FoglioDiStile::bloccoDelTema).toList();
        String css = new String(leggi("/css/picus.css"), StandardCharsets.UTF_8);
        Matcher blocchi = Pattern.compile(":root\\[data-tema=\"([A-Z_]+)\"]").matcher(css);
        while (blocchi.find()) {
            assertThat(previsti).contains(":root[data-tema=\"" + blocchi.group(1) + "\"]");
        }
    }

    @Test
    @DisplayName("CA-04 Senza scelta la pagina è chiara; Scuro forza i colori scuri, Automatico segue il dispositivo")
    void aspettiNelFoglio() {
        assertThat(PICUS.regola(":root").orElseThrow()).containsEntry("color-scheme", "light");
        assertThat(PICUS.regola(":root[data-aspetto=\"SCURO\"]").orElseThrow()).containsEntry("color-scheme", "dark");
        assertThat(PICUS.regola(":root[data-aspetto=\"AUTOMATICO\"]").orElseThrow())
            .containsEntry("color-scheme", "light dark");
        assertThat(PICUS.regola(":root[data-aspetto=\"CHIARO\"]")).as("Chiaro è il predefinito di :root").isEmpty();
        assertThat(AspettoInterfaccia.PREDEFINITO).isEqualTo(AspettoInterfaccia.CHIARO);
    }

    private static byte[] leggi(String percorso) {
        try (InputStream dati = ContrastiTemiTest.class.getClassLoader().getResourceAsStream("static" + percorso)) {
            assertThat(dati).as(percorso).isNotNull();
            return dati.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
