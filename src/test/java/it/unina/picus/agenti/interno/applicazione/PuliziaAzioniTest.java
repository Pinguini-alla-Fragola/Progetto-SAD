package it.unina.picus.agenti.interno.applicazione;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@DisplayName("Assistenti AI: le azioni preparate da più di 30 giorni si cancellano a lotti")
@Tag("unit")
@Tag("task-611")
class PuliziaAzioniTest {

    private static final Instant ADESSO = Instant.parse("2026-12-13T03:00:00Z");

    @Test
    @DisplayName("Continua finché un lotto non è pieno")
    void aLotti() {
        ArchivioAzioni archivio = mock(ArchivioAzioni.class);
        Instant limite = ADESSO.minus(PuliziaAzioni.CONSERVAZIONE);
        when(archivio.eliminaPrimaDi(limite, PuliziaAzioni.LOTTO)).thenReturn(PuliziaAzioni.LOTTO, 3);

        new PuliziaAzioni(archivio, Clock.fixed(ADESSO, ZoneOffset.UTC)).eliminaAzioniVecchie();

        verify(archivio, times(2)).eliminaPrimaDi(limite, PuliziaAzioni.LOTTO);
    }

    @Test
    @DisplayName("Senza azioni vecchie fa una sola lettura")
    void nienteDaCancellare() {
        ArchivioAzioni archivio = mock(ArchivioAzioni.class);
        Instant limite = ADESSO.minus(PuliziaAzioni.CONSERVAZIONE);

        new PuliziaAzioni(archivio, Clock.fixed(ADESSO, ZoneOffset.UTC)).eliminaAzioniVecchie();

        verify(archivio).eliminaPrimaDi(limite, PuliziaAzioni.LOTTO);
    }
}
