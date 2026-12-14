package it.unina.picus.monitoraggio.interno.applicazione;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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

    private void operatoriAttivi(Set<UUID> operatori) {
        when(utenze.elencoAccountAttivi(RuoloUtente.OPERATORE)).thenReturn(operatori.stream()
            .map(id -> new AccountSintetico(id, "Operatore", RuoloUtente.OPERATORE, StatoUtenza.ATTIVO))
            .toList());
    }

    private void autori(Set<UUID> operatori) {
        when(archivio.autoriDelTrimestre(TRIMESTRE, TipoScheda.OPERATORE)).thenReturn(operatori);
    }

    static Stream<Arguments> trimestriCompleti() {
        return Stream.of(
            Arguments.argumentSet("l'ultima scheda attesa completa il trimestre", Set.of(MARCO, ANNA, LUCA),
                Set.of(MARCO, ANNA, LUCA)),
            Arguments.argumentSet("la scheda di un operatore non più attivo non serve né ostacola",
                Set.of(MARCO, ANNA), Set.of(MARCO, ANNA, REVOCATO)));
    }

    @ParameterizedTest
    @MethodSource("trimestriCompleti")
    @DisplayName("Trimestre completo per gli operatori attivi: si chiede la notifica del trimestre (l'unicità per "
        + "account è provata nei test di integrazione e nel black box)")
    void trimestreCompleto(Set<UUID> attivi, Set<UUID> autori) {
        operatoriAttivi(attivi);
        autori(autori);

        avviso.seCompleto(TRIMESTRE);

        verify(notifiche).notificaSchedeComplete(2026, 3);
    }

    static Stream<Arguments> trimestriIncompleti() {
        return Stream.of(
            Arguments.argumentSet("nessun autore", Set.of(MARCO, ANNA), Set.of()),
            Arguments.argumentSet("la singola scheda di un trimestre ancora incompleto", Set.of(MARCO, ANNA, LUCA),
                Set.of(MARCO)),
            Arguments.argumentSet("manca la scheda di un solo operatore attivo", Set.of(MARCO, ANNA, LUCA),
                Set.of(MARCO, ANNA)));
    }

    @ParameterizedTest
    @MethodSource("trimestriIncompleti")
    @DisplayName("Trimestre incompleto: nessuna notifica")
    void trimestreIncompleto(Set<UUID> attivi, Set<UUID> autori) {
        operatoriAttivi(attivi);
        autori(autori);

        avviso.seCompleto(TRIMESTRE);

        verifyNoInteractions(notifiche);
    }

    @Test
    @DisplayName("Il trimestre si blocca prima di leggerne gli autori, così due invii concorrenti non si perdono")
    void bloccoPrimaDellaLettura() {
        operatoriAttivi(Set.of(MARCO));
        autori(Set.of(MARCO));

        avviso.seCompleto(TRIMESTRE);

        InOrder ordine = inOrder(archivio, notifiche);
        ordine.verify(archivio).bloccaTrimestre(TRIMESTRE);
        ordine.verify(archivio).autoriDelTrimestre(TRIMESTRE, TipoScheda.OPERATORE);
        ordine.verify(notifiche).notificaSchedeComplete(2026, 3);
    }

    @Test
    @DisplayName("Si contano solo le schede degli operatori, mai quelle delle OPT")
    void soloSchedeDegliOperatori() {
        operatoriAttivi(Set.of(MARCO, ANNA));
        autori(Set.of(MARCO));

        avviso.seCompleto(TRIMESTRE);

        verify(archivio, never()).autoriDelTrimestre(TRIMESTRE, TipoScheda.OPT);
    }
}
