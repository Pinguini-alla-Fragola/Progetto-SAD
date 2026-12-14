package it.unina.picus.monitoraggio.interno.applicazione;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchede;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.AccountSintetico;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;

/**
 * Test di unità della #385 sulla notifica «Schede del trimestre complete» (story #382, criterio 5 e caso escluso
 * della singola scheda), con archivio delle schede, account e porta delle notifiche sostituiti da mock.
 *
 * Il trimestre è completo quando ogni operatore attivo ha inviato la sua scheda. Classi di equivalenza sugli autori
 * del trimestre: nessuno, una parte degli operatori attivi, tutti, tutti più un operatore non più attivo. La singola
 * scheda di un trimestre ancora incompleto non produce notifiche.
 */
@ExtendWith(MockitoExtension.class)
@Tag("task-385")
@Tag("unit")
@DisplayName("#385 Notifica delle schede del trimestre complete")
class AvvisoSchedeCompleteTest {

    private static final Trimestre TRIMESTRE = new Trimestre(2026, 3);
    private static final UUID MARCO = UUID.fromString("00000000-0000-4000-8000-000000000011");
    private static final UUID ANNA = UUID.fromString("00000000-0000-4000-8000-000000000012");
    private static final UUID LUCA = UUID.fromString("00000000-0000-4000-8000-000000000013");
    private static final UUID REVOCATO = UUID.fromString("00000000-0000-4000-8000-000000000014");

    @Mock
    private ArchivioSchede archivio;
    @Mock
    private UtenzeApi utenze;
    @Mock
    private NotificheMonitoraggioApi notifiche;

    private AvvisoSchedeComplete avviso;

    @BeforeEach
    void crea() {
        avviso = new AvvisoSchedeComplete(archivio, utenze, notifiche);
    }

    private void operatoriAttivi(UUID... operatori) {
        when(utenze.elencoAccountAttivi(RuoloUtente.OPERATORE)).thenReturn(Arrays.stream(operatori)
            .map(id -> new AccountSintetico(id, "Operatore", RuoloUtente.OPERATORE, StatoUtenza.ATTIVO))
            .toList());
    }

    private void autori(UUID... operatori) {
        when(archivio.autoriDelTrimestre(TRIMESTRE, TipoScheda.OPERATORE)).thenReturn(Set.of(operatori));
    }

    @Test
    @DisplayName("Con l'ultima scheda attesa si chiede la notifica del trimestre (l'unicità per account è provata "
        + "nei test di integrazione e nel black box)")
    void ultimaSchedaAttesa() {
        operatoriAttivi(MARCO, ANNA, LUCA);
        autori(MARCO, ANNA, LUCA);

        avviso.seCompleto(TRIMESTRE);

        verify(notifiche, times(1)).notificaSchedeComplete(2026, 3);
    }

    @Test
    @DisplayName("La singola scheda di un trimestre ancora incompleto non è una notifica")
    void singolaScheda() {
        operatoriAttivi(MARCO, ANNA, LUCA);
        autori(MARCO);

        avviso.seCompleto(TRIMESTRE);

        verify(notifiche, never()).notificaSchedeComplete(anyInt(), anyInt());
    }

    @Test
    @DisplayName("Manca la scheda di un solo operatore attivo: ancora nessuna notifica")
    void mancaUnaScheda() {
        operatoriAttivi(MARCO, ANNA, LUCA);
        autori(MARCO, ANNA);

        avviso.seCompleto(TRIMESTRE);

        verify(notifiche, never()).notificaSchedeComplete(anyInt(), anyInt());
    }

    @Test
    @DisplayName("La scheda di un operatore non più attivo non serve né ostacola: contano gli operatori attivi")
    void operatoreNonPiuAttivo() {
        operatoriAttivi(MARCO, ANNA);
        autori(MARCO, ANNA, REVOCATO);

        avviso.seCompleto(TRIMESTRE);

        verify(notifiche).notificaSchedeComplete(2026, 3);
    }

    @Test
    @DisplayName("Il trimestre si blocca prima di leggerne gli autori, così due invii concorrenti non si perdono")
    void bloccoPrimaDellaLettura() {
        operatoriAttivi(MARCO);
        autori(MARCO);

        avviso.seCompleto(TRIMESTRE);

        InOrder ordine = inOrder(archivio, notifiche);
        ordine.verify(archivio).bloccaTrimestre(TRIMESTRE);
        ordine.verify(archivio).autoriDelTrimestre(TRIMESTRE, TipoScheda.OPERATORE);
        ordine.verify(notifiche).notificaSchedeComplete(2026, 3);
    }

    @Test
    @DisplayName("Si contano solo le schede degli operatori, mai quelle delle OPT")
    void soloSchedeDegliOperatori() {
        operatoriAttivi(MARCO, ANNA);
        autori(MARCO);

        avviso.seCompleto(TRIMESTRE);

        verify(archivio).autoriDelTrimestre(TRIMESTRE, TipoScheda.OPERATORE);
        verify(archivio, never()).autoriDelTrimestre(TRIMESTRE, TipoScheda.OPT);
        verify(notifiche, never()).notificaSchedeComplete(anyInt(), anyInt());
    }

    @Test
    @DisplayName("Nessun autore e operatori attivi: nessuna notifica")
    void nessunAutore() {
        operatoriAttivi(MARCO, ANNA);
        when(archivio.autoriDelTrimestre(TRIMESTRE, TipoScheda.OPERATORE)).thenReturn(Set.of());

        avviso.seCompleto(TRIMESTRE);

        verify(notifiche, never()).notificaSchedeComplete(anyInt(), anyInt());
    }
}
