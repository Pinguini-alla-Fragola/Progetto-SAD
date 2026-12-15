package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.EsportazioneOptService;
import it.unina.picus.utenze.interno.applicazione.ImportazioneOptService;

@Tag("unit")
@Tag("task-672")
class ImportazioneOptControllerTest {

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "2026-12-31T22:59:59Z, PICUS_OPT_2026-12-31.csv",
            "2026-12-31T23:00:00Z, PICUS_OPT_2027-01-01.csv",
            "2026-06-30T22:00:00Z, PICUS_OPT_2026-07-01.csv"
    })
    @DisplayName("#669 CA-04 · La data del file cambia alla mezzanotte italiana anche in ora legale")
    void dataItalianaDelDownload(Instant istante, String nomeAtteso) throws Exception {
        var banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
        var esportazione = mock(EsportazioneOptService.class);
        when(esportazione.esporta(banco)).thenReturn(new byte[0]);
        var controller = new ImportazioneOptController(mock(ImportazioneOptService.class), esportazione,
                Clock.fixed(istante, ZoneOffset.UTC));

        var risposta = controller.esporta(banco);

        assertThat(risposta.getHeaders().getContentDisposition().getFilename()).isEqualTo(nomeAtteso);
    }
}
