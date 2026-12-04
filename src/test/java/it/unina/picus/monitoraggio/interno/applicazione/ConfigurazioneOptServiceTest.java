package it.unina.picus.monitoraggio.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.any;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioVersioniCategorie;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioJpa;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioRepository;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

/**
 * La configurazione del monitoraggio è una riga unica garantita dalla migrazione: la sua assenza è
 * un errore tecnico trattato allo stesso modo in lettura e in scrittura, e l'orologio arriva dal contesto.
 */
@Tag("unit")
@DisplayName("Configurazione unica del monitoraggio e orologio dal contesto")
class ConfigurazioneOptServiceTest {

    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(
            UUID.fromString("00000000-0000-0000-0000-0000000000b1"), RuoloUtente.BANCO);
    private static final Instant SCADENZA = Instant.parse("2026-06-30T22:00:00Z");
    private static final String PAGINA_DA_RICARICARE =
            "La pagina è stata aperta prima di un aggiornamento. Ricaricala e ripeti l'operazione.";

    private ConfigurazioneMonitoraggioRepository repository;
    private ConfigurazioneOptService servizio;

    @BeforeEach
    void prepara() {
        repository = mock(ConfigurazioneMonitoraggioRepository.class, CALLS_REAL_METHODS);
        servizio = new ConfigurazioneOptService(repository, mock(ArchivioVersioniCategorie.class),
                Clock.fixed(Instant.parse("2026-05-10T10:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    @DisplayName("La riga unica si legge con il suo identificativo nominato")
    void rigaUnica() {
        var riga = new ConfigurazioneMonitoraggioJpa(ConfigurazioneMonitoraggioJpa.ID_UNICO, true, SCADENZA);
        doReturn(Optional.of(riga)).when(repository).findById(ConfigurazioneMonitoraggioJpa.ID_UNICO);

        assertThat(repository.unica()).isSameAs(riga);
        var stato = servizio.leggiConfigurazioneCorrezioni(BANCO);
        assertThat(stato.correzioniAbilitate()).isTrue();
        assertThat(stato.scadenzaCorrezioni()).isEqualTo(SCADENZA);
    }

    @Test
    @DisplayName("Senza la riga unica lettura e aggiornamento falliscono allo stesso modo, senza crearla")
    void rigaAssente() {
        doReturn(Optional.empty()).when(repository).findById(ConfigurazioneMonitoraggioJpa.ID_UNICO);
        doReturn(Optional.empty()).when(repository).bloccaInScrittura();

        assertThatThrownBy(() -> servizio.leggiConfigurazioneCorrezioni(BANCO))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Configurazione del monitoraggio assente.");
        assertThatThrownBy(() -> servizio.aggiornaConfigurazioneCorrezioni(BANCO, true, SCADENZA, 0L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Configurazione del monitoraggio assente.");
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("L'aggiornamento modifica la riga bloccata senza salvarne una nuova")
    void aggiornamento() {
        var riga = new ConfigurazioneMonitoraggioJpa(ConfigurazioneMonitoraggioJpa.ID_UNICO, false, null);
        doReturn(Optional.of(riga)).when(repository).bloccaInScrittura();
        doNothing().when(repository).flush();

        var stato = servizio.aggiornaConfigurazioneCorrezioni(BANCO, true, SCADENZA, 0L);

        assertThat(stato.correzioniAbilitate()).isTrue();
        assertThat(riga.isCorrezioniAbilitate()).isTrue();
        assertThat(riga.getScadenzaCorrezioni()).isEqualTo(SCADENZA);
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("Su una revisione superata l'aggiornamento è rifiutato e la riga resta com'era")
    void revisioneSuperata() {
        var riga = new ConfigurazioneMonitoraggioJpa(ConfigurazioneMonitoraggioJpa.ID_UNICO, false, null);
        doReturn(Optional.of(riga)).when(repository).bloccaInScrittura();

        assertThatThrownBy(() -> servizio.aggiornaConfigurazioneCorrezioni(BANCO, true, SCADENZA, 5L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Le regole sono cambiate. Ricaricale prima di salvarle.");
        assertThat(riga.isCorrezioniAbilitate()).isFalse();
    }

    @Test
    @DisplayName("Senza revisione le regole non si aggiornano: conflitto con l'invito a ricaricare, senza bloccare la riga")
    void regoleSenzaRevisione() {
        assertThatThrownBy(() -> servizio.aggiornaConfigurazioneCorrezioni(BANCO, true, SCADENZA, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(PAGINA_DA_RICARICARE);
        verify(repository, never()).bloccaInScrittura();
    }

    @Test
    @DisplayName("Una revisione negativa delle regole resta un dato non valido")
    void regoleConRevisioneNegativa() {
        assertThatThrownBy(() -> servizio.aggiornaConfigurazioneCorrezioni(BANCO, true, SCADENZA, -1L))
                .isInstanceOf(DatiConteggiNonValidiException.class)
                .satisfies(errore -> assertThat(((DatiConteggiNonValidiException) errore).campi())
                        .containsKey("versioneRecord"));
        verify(repository, never()).bloccaInScrittura();
    }

    @Test
    @DisplayName("Senza revisione la pubblicazione non parte: conflitto con l'invito a ricaricare")
    void pubblicazioneSenzaRevisione() {
        var archivio = mock(ArchivioVersioniCategorie.class);
        var conArchivio = new ConfigurazioneOptService(repository, archivio,
                Clock.fixed(Instant.parse("2026-05-10T10:00:00Z"), ZoneOffset.UTC));

        assertThatThrownBy(() -> conArchivio.pubblicaVersione(BANCO, TracciatoMonitoraggio.TM_OPT_01,
                UUID.randomUUID(), new Trimestre(2026, 2), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(PAGINA_DA_RICARICARE);
        verifyNoInteractions(archivio);
    }
}
