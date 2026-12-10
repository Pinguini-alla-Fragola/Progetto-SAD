package it.unina.picus.registro.interno.applicazione;

import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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

    @Test
    @DisplayName("Senza voci scadute basta un'eliminazione con il limite di sei mesi prima, ora di Roma")
    void nessunaVoce() {
        when(archivio.eliminaPrimaDi(LIMITE_SEI_MESI, LOTTO)).thenReturn(0);

        conservazione.eliminaVociScadute();

        verify(archivio).eliminaPrimaDi(LIMITE_SEI_MESI, LOTTO);
        verifyNoMoreInteractions(archivio);
    }

    @Test
    @DisplayName("Un lotto non pieno chiude la pulizia")
    void menoDiUnLotto() {
        when(archivio.eliminaPrimaDi(LIMITE_SEI_MESI, LOTTO)).thenReturn(LOTTO - 1);

        conservazione.eliminaVociScadute();

        verify(archivio).eliminaPrimaDi(LIMITE_SEI_MESI, LOTTO);
        verifyNoMoreInteractions(archivio);
    }

    @Test
    @DisplayName("Un lotto pieno fa ripartire l'eliminazione finché un lotto non è pieno")
    void piuLotti() {
        when(archivio.eliminaPrimaDi(LIMITE_SEI_MESI, LOTTO)).thenReturn(LOTTO, LOTTO, 12);

        conservazione.eliminaVociScadute();

        verify(archivio, times(3)).eliminaPrimaDi(LIMITE_SEI_MESI, LOTTO);
        verifyNoMoreInteractions(archivio);
    }

    @Test
    @DisplayName("Esattamente un lotto richiede un secondo giro, che non trova altro")
    void esattamenteUnLotto() {
        when(archivio.eliminaPrimaDi(LIMITE_SEI_MESI, LOTTO)).thenReturn(LOTTO, 0);

        conservazione.eliminaVociScadute();

        verify(archivio, times(2)).eliminaPrimaDi(LIMITE_SEI_MESI, LOTTO);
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
    }
}