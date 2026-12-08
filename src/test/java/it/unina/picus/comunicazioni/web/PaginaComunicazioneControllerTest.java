package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.ComunicazioneSalvata;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;

/** Testi calcolati dalla pagina della comunicazione: platea, peso degli allegati e paragrafi. */
@Tag("unit")
@DisplayName("Pagina della comunicazione: testi")
class PaginaComunicazioneControllerTest {

    @ParameterizedTest(name = "{0} a {1}: «{2}»")
    @CsvSource({
            "GRUPPO_OPERATORI, 20, Gruppo di operatori · 20 persone",
            "TUTTI_GLI_OPERATORI, 1, Tutti gli operatori · 1 persona",
            "GRUPPO_OPT, 3, Gruppo di OPT · 3 organizzazioni",
            "TUTTE_LE_OPT, 1, Tutte le OPT · 1 organizzazione",
            "GRUPPO_OPT_E_OPERATORI, 33, OPT e operatori · 33 destinatari",
            "GRUPPO_OPT_E_OPERATORI, 1, OPT e operatori · 1 destinatario"
    })
    void platea(TipoDestinatari tipo, int destinatari, String atteso) {
        var comunicazione = new ComunicazioneSalvata(UUID.randomUUID(), "Oggetto", "Testo", tipo,
                GenereComunicazione.COMUNICAZIONE, Instant.EPOCH, List.of(), destinatari, null, null);

        assertThat(PaginaComunicazioneController.platea(comunicazione)).isEqualTo(atteso);
    }

    @ParameterizedTest(name = "{0} byte: {1}")
    @CsvSource({
            "0, 0 B",
            "1023, 1023 B",
            "1024, 1 KB",
            "245760, 240 KB",
            "1572864, '1,5 MB'",
            "10485760, 10 MB"
    })
    void dimensione(long byteFile, String atteso) {
        assertThat(PaginaComunicazioneController.dimensione(byteFile)).isEqualTo(atteso);
    }

    @Test
    @DisplayName("Le righe vuote dividono i paragrafi; gli a capo singoli restano nel paragrafo")
    void paragrafi() {
        String testo = "  Primo paragrafo\ncon un a capo.\r\n \r\nSecondo.\n\n\n\nTerzo.\n\n";

        assertThat(PaginaComunicazioneController.paragrafi(testo))
                .containsExactly("Primo paragrafo\ncon un a capo.", "Secondo.", "Terzo.");
    }

    @Test
    @DisplayName("Un testo di soli spazi non produce paragrafi vuoti")
    void testoVuoto() {
        assertThat(PaginaComunicazioneController.paragrafi(" \n \n ")).isEmpty();
    }
}
