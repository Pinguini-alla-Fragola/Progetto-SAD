package it.unina.picus.stato.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** DUP-116: un solo scrittore sulla cartella degli archivi. */
@DisplayName("Blocco degli archivi: una sola istanza per cartella")
class BloccoArchiviTest {

    @TempDir
    Path cartella;

    @Test
    @DisplayName("Una seconda istanza sulla stessa cartella non parte e dice perché")
    void secondaIstanzaRifiutata() throws Exception {
        try (var primo = BloccoArchivi.prendi(cartella)) {
            assertThatThrownBy(() -> BloccoArchivi.prendi(cartella))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("già usati da un'altra istanza")
                    .hasMessageContaining("STATO_ARCHIVIO");
        }
    }

    @Test
    @DisplayName("Chiuso il primo, la cartella si può usare di nuovo, come dopo un riavvio")
    void riusoDopoLaChiusura() throws Exception {
        BloccoArchivi.prendi(cartella).close();
        assertThatCode(() -> BloccoArchivi.prendi(cartella).close()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Cartelle diverse non si bloccano a vicenda")
    void cartelleDiverse() throws Exception {
        try (var a = BloccoArchivi.prendi(cartella.resolve("a")); var b = BloccoArchivi.prendi(cartella.resolve("b"))) {
            assertThat(cartella.resolve("a").resolve(BloccoArchivi.NOME)).exists();
        }
    }
}
