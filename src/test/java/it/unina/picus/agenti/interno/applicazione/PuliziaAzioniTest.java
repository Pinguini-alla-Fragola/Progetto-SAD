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

@DisplayName("Assistenti AI: azioni, collegamenti chiusi e tentativi di oltre 30 giorni si cancellano a lotti")
@Tag("unit")
@Tag("task-611")
class PuliziaAzioniTest {

    private static final Instant ADESSO = Instant.parse("2026-12-13T03:00:00Z");

    private final ArchivioAzioni archivio = mock(ArchivioAzioni.class);
    private final ArchivioAssistenti assistenti = mock(ArchivioAssistenti.class);

    @Test
    @DisplayName("Continua finché un lotto non è pieno")
    void aLotti() {
        Instant limite = ADESSO.minus(PuliziaAzioni.CONSERVAZIONE);
        when(archivio.eliminaPrimaDi(limite, PuliziaAzioni.LOTTO)).thenReturn(PuliziaAzioni.LOTTO, 3);
        when(assistenti.eliminaCollegamentiChiusiPrimaDi(limite, PuliziaAzioni.LOTTO))
                .thenReturn(PuliziaAzioni.LOTTO, PuliziaAzioni.LOTTO, 0);
        when(assistenti.eliminaTentativiDecisiPrimaDi(limite, PuliziaAzioni.LOTTO)).thenReturn(PuliziaAzioni.LOTTO, 1);

        new PuliziaAzioni(archivio, assistenti, Clock.fixed(ADESSO, ZoneOffset.UTC)).elimina();

        verify(archivio, times(2)).eliminaPrimaDi(limite, PuliziaAzioni.LOTTO);
        verify(assistenti, times(3)).eliminaCollegamentiChiusiPrimaDi(limite, PuliziaAzioni.LOTTO);
        verify(assistenti, times(2)).eliminaTentativiDecisiPrimaDi(limite, PuliziaAzioni.LOTTO);
    }

    @Test
    @DisplayName("Senza righe vecchie fa una sola passata")
    void nienteDaCancellare() {
        Instant limite = ADESSO.minus(PuliziaAzioni.CONSERVAZIONE);

        new PuliziaAzioni(archivio, assistenti, Clock.fixed(ADESSO, ZoneOffset.UTC)).elimina();

        verify(archivio).eliminaPrimaDi(limite, PuliziaAzioni.LOTTO);
        verify(assistenti).eliminaCollegamentiChiusiPrimaDi(limite, PuliziaAzioni.LOTTO);
        verify(assistenti).eliminaTentativiDecisiPrimaDi(limite, PuliziaAzioni.LOTTO);
    }
}
