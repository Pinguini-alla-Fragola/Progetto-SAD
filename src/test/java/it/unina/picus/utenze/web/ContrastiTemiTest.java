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
 * del menu dell'account in scrivania.css e quelle di base delle pagine dell'area riservata. Soglie: 4.5:1 per il
 * testo normale (criterio 1.4.3) e 3:1 per bordi, contorni del focus e icone (criterio 1.4.11).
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

    /** Coppia da verificare: token del primo piano, token dello sfondo, soglia e dove compare. */
    private record Coppia(String primoPiano, String sfondo, double soglia, String dove) {}

    private static final List<Coppia> COPPIE = List.of(
        // menu dell'account (scrivania.css)
        new Coppia("color-deep", "color-raised", TESTO, "nome dell'account, voci, temi e aspetto scelto"),
        new Coppia("color-slate-600", "color-raised", TESTO, "ruolo sotto il nome e titoli Tema e Aspetto"),
        new Coppia("color-slate-700", "color-slate-100", TESTO, "aspetti non scelti nei segmenti"),
        new Coppia("color-slate-700", "color-raised", TESTO, "voci di Aiuto non ancora pubblicate"),
        new Coppia("color-warning", "color-warning-bg", TESTO, "etichetta «In arrivo»"),
        new Coppia("color-danger", "color-raised", TESTO, "motivo di un tema non salvato o di un'uscita non riuscita"),
        new Coppia("color-paper", "color-primary", TESTO, "iniziali nel cerchio dell'account"),
        new Coppia("color-paper", "color-deep", TESTO, "iniziali nel cerchio al passaggio del puntatore"),
        new Coppia("color-focus", "color-raised", NON_TESTO, "contorno del focus nel menu"),
        new Coppia("color-primary", "color-raised", NON_TESTO, "bordo del tema scelto"),
        new Coppia("color-primary", "color-ground", NON_TESTO, "icone dei pulsanti della testata"),
        // pagine dell'area riservata (picus.css)
        new Coppia("color-deep", "color-ground", TESTO, "testo delle pagine"),
        new Coppia("color-deep", "color-paper", TESTO, "testo sulle sezioni"),
        new Coppia("color-deep", "color-white", TESTO, "testo sui pannelli"),
        new Coppia("color-primary", "color-ground", TESTO, "collegamenti sul fondo della pagina"),
        new Coppia("color-primary", "color-white", TESTO, "collegamenti sui pannelli"),
        new Coppia("color-slate-600", "color-white", TESTO, "testo secondario sui pannelli"),
        new Coppia("color-slate-600", "color-ground", TESTO, "testo secondario sul fondo della pagina"),
        new Coppia("color-white", "color-primary", TESTO, "testo dei pulsanti principali"),
        new Coppia("color-danger", "color-danger-bg", TESTO, "avvisi di errore"),
        new Coppia("color-success", "color-success-bg", TESTO, "avvisi di esito positivo"),
        new Coppia("color-on-chrome", "color-chrome", TESTO, "voci del menu laterale"),
        new Coppia("color-on-accent", "color-accent", TESTO, "testo sui pulsanti arancio"),
        new Coppia("color-focus", "color-ground", NON_TESTO, "contorno del focus nelle pagine"));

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
            String primoPiano = PICUS.colore(tema, scuro, coppia.primoPiano());
            String sfondo = PICUS.colore(tema, scuro, coppia.sfondo());
            double rapporto = FoglioDiStile.contrasto(primoPiano, sfondo);
            if (rapporto < coppia.soglia()) {
                sottoSoglia.add(String.format("%s (%s %s su %s %s): %.2f:1, serve %.1f:1", coppia.dove(),
                    coppia.primoPiano(), primoPiano, coppia.sfondo(), sfondo, rapporto, coppia.soglia()));
            }
        }

        assertThat(sottoSoglia).as("coppie sotto soglia con %s %s", tema, nomeAspetto).isEmpty();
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
