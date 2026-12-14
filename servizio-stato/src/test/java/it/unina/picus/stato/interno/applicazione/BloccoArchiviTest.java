package it.unina.picus.stato.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;

/** DUP-116: un solo scrittore su ogni archivio, anche quando gli archivi del team stanno in un'altra cartella. */
@DisplayName("Blocco degli archivi: una sola istanza per cartella")
class BloccoArchiviTest {
    private static final ComponenteMonitorato PICUS =
            new ComponenteMonitorato("picus", "PICUS", URI.create("http://127.0.0.1:1/salute"), true, false);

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

    @Test
    @DisplayName("Due storici distinti con lo stesso file degli incidenti: la seconda istanza non parte")
    void storiciDistintiStessoArchivioDelTeam() throws Exception {
        var condivisi = cartella.resolve("gestione");
        var gestione = new ProprietaGestione(null, condivisi.resolve("incidenti.json"), null);
        var prima = PercorsiArchivi.da(proprieta(cartella.resolve("a")), gestione);
        var seconda = PercorsiArchivi.da(proprieta(cartella.resolve("b")), gestione);

        try (var blocco = BloccoArchivi.prendi(prima)) {
            assertThat(condivisi.resolve(BloccoArchivi.NOME)).exists();
            assertThatThrownBy(() -> BloccoArchivi.prendi(seconda))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(condivisi.toAbsolutePath().normalize().toString())
                    .hasMessageContaining("STATO_ARCHIVIO_INCIDENTI");
            assertThat(cartella.resolve("b").resolve(BloccoArchivi.NOME)).as("bloccata e poi rilasciata").exists();
        }
        assertThatCode(() -> BloccoArchivi.prendi(seconda).close()).as("rilasciati tutti i blocchi della prima")
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Anche il file delle manutenzioni fuori dalla cartella dello storico è protetto")
    void manutenzioniFuoriDallaCartella() throws Exception {
        var gestione = new ProprietaGestione(null, null, cartella.resolve("calendario").resolve("manutenzioni.json"));
        var prima = PercorsiArchivi.da(proprieta(cartella.resolve("a")), gestione);
        var seconda = PercorsiArchivi.da(proprieta(cartella.resolve("b")), gestione);

        try (var blocco = BloccoArchivi.prendi(prima)) {
            assertThatThrownBy(() -> BloccoArchivi.prendi(seconda)).isInstanceOf(IllegalStateException.class);
            // La cartella dello storico della seconda istanza è stata liberata dopo il rifiuto.
            assertThatCode(() -> BloccoArchivi.prendi(cartella.resolve("b")).close()).doesNotThrowAnyException();
        }
    }

    private static ProprietaStato proprieta(Path cartellaStorico) {
        return new ProprietaStato(List.of(PICUS), null, null, cartellaStorico.resolve("giorni.json"));
    }
}
