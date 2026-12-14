package it.unina.picus.stato.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import it.unina.picus.stato.api.StatoPubblico.StatoServizio;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import tools.jackson.databind.json.JsonMapper;

/** STATE-107: lo storico giornaliero non dipende dalla configurazione corrente. */
@DisplayName("Storico giornaliero: componenti tolti e finestra di 90 giorni")
class ArchivioGiornalieroTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final LocalDate OGGI = LocalDate.of(2026, 12, 10);

    @TempDir
    Path cartella;

    private ArchivioGiornaliero archivio(String... componenti) {
        var elenco = Arrays.stream(componenti).map(id ->
                new ComponenteMonitorato(id, id, URI.create("http://127.0.0.1:1/" + id), false, false)).toList();
        return new ArchivioGiornaliero(new ProprietaStato(elenco, null, null, cartella.resolve("giorni.json")), JSON);
    }

    @Test
    @DisplayName("Un componente tolto tra due avvii ritrova i suoi giorni quando torna")
    void componenteToltoERimesso() {
        var primo = archivio("picus", "posta");
        primo.registra("posta", OGGI.minusDays(3), StatoServizio.NON_DISPONIBILE);
        primo.salva();

        var senzaPosta = archivio("picus");
        senzaPosta.limita(OGGI);
        senzaPosta.registra("picus", OGGI, StatoServizio.OPERATIVO);
        senzaPosta.salva();

        var rimessa = archivio("picus", "posta");
        assertThat(rimessa.registra("posta", OGGI, StatoServizio.OPERATIVO))
                .containsEntry(OGGI.minusDays(3), StatoServizio.NON_DISPONIBILE);
    }

    @Test
    @DisplayName("I giorni fuori dalla finestra si tolgono, e con loro il componente che non ne ha più")
    void giorniFuoriFinestra() {
        var archivio = archivio("picus");
        archivio.registra("vecchio", OGGI.minusDays(90), StatoServizio.OPERATIVO);
        archivio.registra("picus", OGGI.minusDays(89), StatoServizio.DEGRADATO);
        archivio.limita(OGGI);
        archivio.salva();

        var riletto = archivio("picus");
        assertThat(riletto.registra("picus", OGGI, StatoServizio.OPERATIVO))
                .containsOnlyKeys(OGGI.minusDays(89), OGGI);
        assertThat(riletto.registra("vecchio", OGGI, StatoServizio.OPERATIVO)).containsOnlyKeys(OGGI);
    }
}
