package it.unina.picus.stato.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Gli archivi del team non possono coincidere con il file dei disservizi automatici (#495). */
@DisplayName("#495 Percorsi degli archivi del servizio di stato")
class PercorsiArchiviTest {

    private static final Path CARTELLA = Path.of("archivi-di-prova");
    private static final Path STORICO = CARTELLA.resolve("giorni.json");

    @ParameterizedTest(name = "incidenti in {0}")
    @ValueSource(strings = {"giorni.json.incidenti.json", "giorni.json.incidenti.json.tmp"})
    @DisplayName("Gli incidenti del team nel file dei disservizi automatici, o nel suo temporaneo: il servizio non parte")
    void incidentiNelFileDeiDisservizi(String nome) {
        assertThatThrownBy(() -> new PercorsiArchivi(STORICO, CARTELLA.resolve(nome),
                CARTELLA.resolve("manutenzioni.json")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("giorni.json.incidenti.json");
    }

    @Test
    @DisplayName("Le manutenzioni nel file dei disservizi automatici: il servizio non parte")
    void manutenzioniNelFileDeiDisservizi() {
        assertThatThrownBy(() -> new PercorsiArchivi(STORICO, CARTELLA.resolve("incidenti.json"),
                CARTELLA.resolve("giorni.json.incidenti.json")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Lo stesso file scritto in due modi, con ./ davanti, è lo stesso file")
    void stessoFileConPercorsiDiversi() {
        assertThatThrownBy(() -> new PercorsiArchivi(STORICO, CARTELLA.resolve("./incidenti.json"),
                CARTELLA.resolve("incidenti.json")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("I percorsi predefiniti, tutti diversi, sono accettati")
    void percorsiPredefiniti() {
        assertThatCode(() -> new PercorsiArchivi(STORICO, CARTELLA.resolve("incidenti.json"),
                CARTELLA.resolve("manutenzioni.json"))).doesNotThrowAnyException();
    }
}
