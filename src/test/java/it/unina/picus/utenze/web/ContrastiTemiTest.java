package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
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
 * Ogni pagina si misura con tutti i fogli che carica, nell'ordine dei collegamenti del suo template: le dashboard di
 * Banco, OPT e Operatore per il menu dell'account e l'area riservata, la pagina di accesso per le pagine pubbliche.
 * Così una dichiarazione di un foglio caricato dopo, anche dentro un gruppo di selettori, prevale come nel browser.
 * I colori si risolvono con var() e light-dark() per ogni combinazione di tema e aspetto: Chiaro e Scuro
 * direttamente, Automatico perché vale l'uno o l'altro secondo il dispositivo e deve superare entrambe le prove.
 *
 * Ogni coppia indica il selettore e la proprietà da cui prende i due colori, e il test misura il token che quella
 * dichiarazione ha davvero nei fogli della pagina. Un secondo test verifica che il token sia ancora quello atteso:
 * se una regola passa a un altro colore, la coppia va aggiornata. Soglie: 4.5:1 per il testo normale (criterio
 * 1.4.3) e 3:1 per bordi, contorni del focus e icone (criterio 1.4.11).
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

    /** Pagine con il menu dell'account e i fogli dell'area riservata. */
    private static final List<String> AREA_RISERVATA = List.of("banco/dashboard", "opt/dashboard",
        "operatore/dashboard");
    /** Pagina pubblica di riferimento, senza area riservata. */
    private static final String ACCESSO = "login";

    private static final double TESTO = 4.5;
    private static final double NON_TESTO = 3.0;

    /** Un colore come lo dichiarano i fogli: in quale regola, in quale proprietà e con quale token atteso. */
    private record Uso(String selettore, String proprieta, String token) {}

    /** Coppia da verificare: dove compare, colore del primo piano, colore dello sfondo, soglia e pagine. */
    private record Coppia(String dove, Uso primoPiano, Uso sfondo, double soglia, boolean areaRiservata) {}

    private static Uso uso(String selettore, String proprieta, String token) {
        return new Uso(selettore, proprieta, token);
    }

    private static Coppia area(String dove, Uso primoPiano, Uso sfondo, double soglia) {
        return new Coppia(dove, primoPiano, sfondo, soglia, true);
    }

    private static final Uso PANNELLO = uso(".pannello-testata", "background", "color-raised");
    private static final Uso SEGMENTI = uso(".menu-account-segmenti", "background", "color-slate-100");
    private static final Uso PAGINA_AREA = uso("body[data-area]", "background", "color-white");
    private static final Uso TESTATA = uso(".workspace-navbar", "background", "color-white");

    private static final List<Coppia> COPPIE = List.of(
        // menu dell'account
        area("voci del menu", uso(".menu-account-voce", "color", "color-deep"), PANNELLO, TESTO),
        area("nome dell'account e nomi dei temi", uso(".pannello-testata", "color", "color-deep"),
            uso(".menu-account-tema", "background", "color-raised"), TESTO),
        area("ruolo sotto il nome", uso(".menu-account-chi strong + span", "color", "color-slate-600"), PANNELLO,
            TESTO),
        area("titoli Tema e Aspetto",
            uso(":is(.menu-account-temi, .menu-account-aspetti) legend", "color", "color-slate-600"), PANNELLO, TESTO),
        area("aspetti non scelti", uso(".menu-account-aspetto", "color", "color-slate-700"), SEGMENTI, TESTO),
        area("aspetto non scelto al passaggio del puntatore",
            uso(".menu-account-aspetto:hover:not(:has(:checked))", "color", "color-deep"), SEGMENTI, TESTO),
        area("aspetto scelto", uso(".menu-account-aspetto:has(:checked)", "color", "color-deep"),
            uso(".menu-account-aspetto:has(:checked)", "background", "color-raised"), TESTO),
        area("voci di Aiuto non ancora pubblicate", uso(".menu-account-aiuto li", "color", "color-slate-700"),
            PANNELLO, TESTO),
        area("voci di Aiuto pubblicate", uso(".menu-account-aiuto-voce", "color", "color-deep"), PANNELLO, TESTO),
        area("etichetta «In arrivo»", uso(".badge-anteprima", "color", "color-warning"),
            uso(".badge-anteprima", "background", "color-warning-bg"), TESTO),
        area("motivo di un tema non salvato o di un'uscita non riuscita",
            uso(".menu-account-esito", "color", "color-danger"), PANNELLO, TESTO),
        area("Esci mentre l'uscita è in corso", uso(".menu-account-voce:disabled", "color", "color-slate-600"),
            PANNELLO, TESTO),
        area("iniziali nel cerchio", uso(".account-cerchio", "color", "color-paper"),
            uso(".account-cerchio", "background", "color-primary"), TESTO),
        area("iniziali nel cerchio al passaggio del puntatore", uso(".account-cerchio", "color", "color-paper"),
            uso(".testata-pulsante.account-cerchio:hover", "background", "color-deep"), TESTO),
        area("icone delle voci del menu", uso(".menu-account-voce .icon", "color", "color-slate-600"), PANNELLO,
            NON_TESTO),
        area("contorno del focus nel menu", uso(".menu-account-voce:focus-visible", "outline", "color-focus"),
            PANNELLO, NON_TESTO),
        area("bordo del tema scelto", uso(".menu-account-tema:has(:checked)", "border-color", "color-primary"),
            uso(".menu-account-tema", "background", "color-raised"), NON_TESTO),
        area("icone dei pulsanti della testata", uso(".testata-pulsante", "color", "color-primary"), TESTATA,
            NON_TESTO),
        area("icone dei pulsanti della testata al passaggio del puntatore",
            uso(".testata-pulsante", "color", "color-primary"),
            uso(".testata-pulsante:hover", "background", "color-mist"), NON_TESTO),
        // pagine dell'area riservata
        area("testo delle pagine dell'area riservata", uso("body", "color", "color-deep"), PAGINA_AREA, TESTO),
        area("collegamenti nell'area riservata", uso("a", "color", "color-primary"), PAGINA_AREA, TESTO),
        area("pulsanti principali", uso(".btn-primary", "color", "color-white"),
            uso(".btn-primary", "background", "color-primary"), TESTO),
        area("pulsanti secondari", uso(".btn-secondary", "color", "color-primary"),
            uso(".btn-secondary", "background", "color-white"), TESTO),
        area("avvisi di errore", uso(".alert-danger", "color", "color-danger"),
            uso(".alert-danger", "background", "color-danger-bg"), TESTO),
        area("avvisi di esito positivo", uso(".alert-success", "color", "color-deep"),
            uso(".alert-success", "background", "color-success-bg"), TESTO),
        area("voci del menu laterale", uso(".menu-laterale", "color", "color-on-chrome"),
            uso(".menu-laterale", "background", "color-chrome"), TESTO),
        area("contorno del focus nelle pagine", uso(":focus-visible", "outline", "color-focus"), PAGINA_AREA,
            NON_TESTO),
        // pagine pubbliche
        new Coppia("testo della pagina di accesso", uso("body", "color", "color-deep"),
            uso("body", "background", "color-ground"), TESTO, false));

    /** Pagine da misurare con le loro coppie: le dashboard per l'area riservata, l'accesso per le pagine pubbliche. */
    static Stream<Arguments> pagine() {
        return Stream.concat(AREA_RISERVATA.stream(), Stream.of(ACCESSO)).map(Arguments::of);
    }

    private static List<Coppia> coppie(String pagina) {
        boolean area = !ACCESSO.equals(pagina);
        return COPPIE.stream().filter(coppia -> coppia.areaRiservata() == area).toList();
    }

    /**
     * Coppie sotto soglia nei fogli dati, con il tema e l'aspetto indicati: per ogni lato della coppia si misura il
     * colore che la dichiarazione ha davvero nei fogli, non il token atteso.
     */
    static List<String> sottoSoglia(FoglioDiStile fogli, List<Coppia> coppie, TemaInterfaccia tema, boolean scuro) {
        List<String> sottoSoglia = new ArrayList<>();
        for (Coppia coppia : coppie) {
            String primoPiano = coloreEffettivo(fogli, coppia.primoPiano(), tema, scuro);
            String sfondo = coloreEffettivo(fogli, coppia.sfondo(), tema, scuro);
            double rapporto = FoglioDiStile.contrasto(primoPiano, sfondo);
            if (rapporto < coppia.soglia()) {
                sottoSoglia.add(String.format(Locale.ROOT, "%s («%s» %s %s su «%s» %s %s): %.2f:1, serve %.1f:1",
                    coppia.dove(),
                    coppia.primoPiano().selettore(), coppia.primoPiano().proprieta(), primoPiano,
                    coppia.sfondo().selettore(), coppia.sfondo().proprieta(), sfondo, rapporto, coppia.soglia()));
            }
        }
        return sottoSoglia;
    }

    /** Lati delle coppie che i fogli dati non dichiarano più con il token atteso. */
    static List<String> scollegate(FoglioDiStile fogli, List<Coppia> coppie) {
        List<String> scollegate = new ArrayList<>();
        for (Coppia coppia : coppie) {
            for (Uso uso : List.of(coppia.primoPiano(), coppia.sfondo())) {
                String valore = dichiarazione(fogli, uso);
                if (valore == null || !valore.contains("var(--" + uso.token() + ")")) {
                    scollegate.add(String.format("%s: «%s» %s vale %s, atteso %s", coppia.dove(), uso.selettore(),
                        uso.proprieta(), valore, uso.token()));
                }
            }
        }
        return scollegate;
    }

    private static String dichiarazione(FoglioDiStile fogli, Uso uso) {
        return fogli.regola(uso.selettore()).map(regola -> regola.get(uso.proprieta())).orElse(null);
    }

    /** Colore della dichiarazione nei fogli: il token di var() che contiene, risolto per tema e aspetto. */
    private static String coloreEffettivo(FoglioDiStile fogli, Uso uso, TemaInterfaccia tema, boolean scuro) {
        String valore = dichiarazione(fogli, uso);
        int inizio = valore == null ? -1 : valore.indexOf("var(--");
        int fine = inizio < 0 ? -1 : valore.indexOf(')', inizio);
        if (fine < 0) {
            throw new AssertionError(String.format("«%s» %s non ha un colore var(--token): %s", uso.selettore(),
                uso.proprieta(), valore));
        }
        return fogli.colore(tema, scuro, valore.substring(inizio + "var(--".length(), fine));
    }

    static Stream<Arguments> combinazioni() {
        List<Arguments> casi = new ArrayList<>();
        for (String pagina : pagine().map(argomenti -> (String) argomenti.get()[0]).toList()) {
            for (TemaInterfaccia tema : TemaInterfaccia.values()) {
                for (boolean scuro : new boolean[] {false, true}) {
                    casi.add(Arguments.of(pagina, tema, scuro ? "scuro" : "chiaro", scuro));
                }
            }
        }
        return casi.stream();
    }

    @ParameterizedTest(name = "{0} {1} {2}")
    @MethodSource("combinazioni")
    @DisplayName("CA-05 Con tutti i fogli della pagina ogni coppia supera la soglia AA, per ogni tema in chiaro e in"
        + " scuro")
    void contrastiAA(String pagina, TemaInterfaccia tema, String nomeAspetto, boolean scuro) {
        FoglioDiStile fogli = FoglioDiStile.diPagina(pagina);

        assertThat(sottoSoglia(fogli, coppie(pagina), tema, scuro))
            .as("coppie sotto soglia in %s con %s %s", pagina, tema, nomeAspetto).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("pagine")
    @DisplayName("CA-05 Ogni coppia misurata è quella che i fogli della pagina dichiarano: stesso selettore,"
        + " proprietà e token")
    void coppieLegateAiSelettori(String pagina) {
        assertThat(scollegate(FoglioDiStile.diPagina(pagina), coppie(pagina)))
            .as("coppie non più dichiarate così dai fogli di %s", pagina).isEmpty();
    }

    @Test
    @DisplayName("CA-05 Le dashboard caricano scrivania.css dopo picus.css: lo sfondo effettivo dell'area è il suo")
    void sfondoDellAreaDaScrivania() {
        for (String pagina : AREA_RISERVATA) {
            List<String> fogli = FoglioDiStile.fogliDellaPagina(pagina);
            assertThat(fogli).as(pagina).containsSubsequence("/css/picus.css", "/css/scrivania.css");
            FoglioDiStile effettivi = FoglioDiStile.diPagina(pagina);
            assertThat(effettivi.regola("body[data-area]").orElseThrow()).as(pagina)
                .containsEntry("background", "var(--color-white)");
            assertThat(effettivi.regola(".workspace-navbar").orElseThrow()).as(pagina)
                .containsEntry("background", "var(--color-white)");
        }
        assertThat(PICUS.regola("body[data-area]").orElseThrow()).as("solo picus.css")
            .containsEntry("background", "var(--color-ground)");
    }

    @Test
    @DisplayName("CA-05 Controprova: se un foglio caricato dopo porta lo sfondo dell'area al colore del testo, la"
        + " coppia sotto soglia viene rilevata")
    void controprovaSfondoSovrascritto() {
        FoglioDiStile alterati = FoglioDiStile.unione(FoglioDiStile.diPagina("banco/dashboard"),
            FoglioDiStile.di("body[data-area], .workspace-navbar { background: var(--color-deep); }"));

        List<String> sottoSoglia = sottoSoglia(alterati, coppie("banco/dashboard"),
            TemaInterfaccia.PREDEFINITO, false);

        assertThat(sottoSoglia).anySatisfy(riga -> assertThat(riga)
            .startsWith("testo delle pagine dell'area riservata").endsWith(": 1.00:1, serve 4.5:1"));
        assertThat(sottoSoglia).anySatisfy(riga -> assertThat(riga).startsWith("icone dei pulsanti della testata ("));
        assertThat(scollegate(alterati, coppie("banco/dashboard")))
            .anySatisfy(riga -> assertThat(riga).contains("«body[data-area]» background vale var(--color-deep)"));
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
        String css = TemplateDiProva.risorsa("static/css/picus.css");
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
}
