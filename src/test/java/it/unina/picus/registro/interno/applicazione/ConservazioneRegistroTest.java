package it.unina.picus.registro.interno.applicazione;

import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.registro.interno.dominio.PeriodoDiConservazione;

/**
 * Test di unità della #376 sulla cancellazione automatica delle voci scadute (story #373, criterio 7).
 *
 * L'archivio è un mock: si verificano il limite calcolato dall'orologio e il ciclo a lotti, che continua finché un
 * lotto è pieno. Valori limite: nessuna voce, meno di un lotto, esattamente un lotto, più lotti.
 */
@ExtendWith(MockitoExtension.class)
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Cancellazione automatica delle voci scadute")
class ConservazioneRegistroTest {

    private static final Instant ORA = Instant.parse("2026-12-10T11:00:00Z");
    private static final Instant LIMITE_SEI_MESI = Instant.parse("2026-06-10T10:00:00Z");
    private static final int LOTTO = ConservazioneRegistro.LOTTO;

    @Mock
    private ArchivioRegistro archivio;

    private ConservazioneRegistro conservazione;

    @BeforeEach
    void crea() {
        conservazione = new ConservazioneRegistro(archivio, new PeriodoDiConservazione(6),
                Clock.fixed(ORA, ZoneOffset.UTC));
    }

    static Stream<Arguments> lotti() {
        return Stream.of(
            arguments("nessuna voce scaduta", List.of(0), 1),
            arguments("meno di un lotto", List.of(LOTTO - 1), 1),
            arguments("esattamente un lotto: un secondo giro non trova altro", List.of(LOTTO, 0), 2),
            arguments("più lotti", List.of(LOTTO, LOTTO, 12), 3));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("lotti")
    @DisplayName("Si elimina a lotti con il limite di sei mesi prima, ora di Roma, finché un lotto non è pieno")
    void eliminazioneALotti(String caso, List<Integer> eliminate, int giri) {
        when(archivio.eliminaPrimaDi(LIMITE_SEI_MESI, LOTTO))
            .thenReturn(eliminate.getFirst(), eliminate.subList(1, eliminate.size()).toArray(Integer[]::new));

        conservazione.eliminaVociScadute();

        verify(archivio, times(giri)).eliminaPrimaDi(LIMITE_SEI_MESI, LOTTO);
        verifyNoMoreInteractions(archivio);
    }

    @Test
    @DisplayName("Il limite segue il periodo configurato")
    void altroPeriodo() {
        ConservazioneRegistro unMese = new ConservazioneRegistro(archivio, new PeriodoDiConservazione(1),
                Clock.fixed(ORA, ZoneOffset.UTC));
        Instant limite = Instant.parse("2026-11-10T11:00:00Z");
        when(archivio.eliminaPrimaDi(limite, LOTTO)).thenReturn(0);

        unMese.eliminaVociScadute();

        verify(archivio).eliminaPrimaDi(limite, LOTTO);
        verifyNoMoreInteractions(archivio);
    }
}