package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Testo della comunicazione ripulito allo stesso modo per l'invio e per l'anteprima: via le righe vuote iniziali e gli
 * spazi finali, con il rientro della prima riga piena che resta (quattro spazi fanno un blocco di codice).
 */
@Tag("unit")
@DisplayName("Testo della comunicazione ripulito prima delle regole")
class NormalizzatoreComunicazioneTest {

    @ParameterizedTest(name = "Con gli a capo «{0}» si tolgono le righe vuote iniziali e resta il rientro")
    @ValueSource(strings = {"\\n", "\\r\\n", "\\r"})
    void righeVuoteIniziali(String acapo) {
        String separatore = acapo.replace("\\n", "\n").replace("\\r", "\r");
        String testo = String.join(separatore, "", " \t", "", "    - latte", "    - pane", "", "  ");

        assertThat(NormalizzatoreComunicazione.contenuto(testo))
                .isEqualTo("    - latte" + separatore + "    - pane");
    }

    @Test
    @DisplayName("Un testo senza righe vuote iniziali tiene il rientro e le righe vuote interne")
    void testoGiaPulito() {
        assertThat(NormalizzatoreComunicazione.contenuto("  Ritiro\n\n\nsabato \t"))
                .isEqualTo("  Ritiro\n\n\nsabato");
    }

    @Test
    @DisplayName("Un testo vuoto o fatto di soli spazi e a capo diventa null")
    void testoVuoto() {
        assertThat(NormalizzatoreComunicazione.contenuto(null)).isNull();
        assertThat(NormalizzatoreComunicazione.contenuto("")).isNull();
        assertThat(NormalizzatoreComunicazione.contenuto(" \r\n\t\n ")).isNull();
    }

    @Test
    @DisplayName("Centomila righe vuote iniziali si tolgono senza esaurire lo stack")
    void moltissimeRigheVuote() {
        String testo = " \n".repeat(100_000) + "\r\n".repeat(100_000) + "    fine";

        assertThat(NormalizzatoreComunicazione.contenuto(testo)).isEqualTo("    fine");
    }
}
