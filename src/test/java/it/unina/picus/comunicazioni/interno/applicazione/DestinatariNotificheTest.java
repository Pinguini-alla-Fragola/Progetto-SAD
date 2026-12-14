package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.DestinatarioMisura;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.RichiestaAnnullata;
import it.unina.picus.comunicazioni.api.AvvisiOperativiApi.EventoTrattativa;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.api.DestinatariAvvisi;
import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi.PassaggioTrimestre;
import it.unina.picus.comunicazioni.api.RiferimentoPratica;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.AccountSintetico;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;

/**
 * Test di unità della #385 su chi riceve ogni notifica del catalogo (story #382, criteri 1, 2, 5 e 6), con archivio,
 * account e segnalazioni sostituiti da mock e orologio fermo.
 *
 * Per ogni riga del catalogo si verifica l'insieme esatto dei destinatari passato all'archivio: gli account attivi del
 * Banco per le notifiche al Banco, la sola OPT richiedente per il rifiuto, OPT richiedente ed erogatore per l'accordo,
 * il solo account interpellato per i contatti. Valori limite sul trimestre delle schede complete (0, 1, 4, 5) e test
 * negativi sui riferimenti dei contatti mancanti o incoerenti.
 */
@ExtendWith(MockitoExtension.class)
@Tag("task-385")
@Tag("unit")
@DisplayName("#385 Destinatari delle notifiche del catalogo")
class DestinatariNotificheTest {

    private static final Instant ORA = Instant.parse("2026-12-10T09:00:00Z");
    private static final UUID BANCO_1 = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID BANCO_2 = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID TITOLARE = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private static final UUID EROGATORE = UUID.fromString("00000000-0000-4000-8000-000000000004");
    private static final UUID RICHIESTA = UUID.fromString("00000000-0000-4000-8000-000000000005");
    private static final UUID CONTATTO = UUID.fromString("00000000-0000-4000-8000-000000000006");
    private static final UUID ESTRANEO = UUID.fromString("00000000-0000-4000-8000-000000000007");
    private static final String MISURA = "Accoglienza e ascolto";
    private static final String COMUNE = "napoli";
    private static final RiferimentoPratica PRATICA = new RiferimentoPratica(RICHIESTA, MISURA, COMUNE);
    private static final Destinatari BANCO = Destinatari.ruolo(RuoloUtente.BANCO);
    /** Gli account attivi del Banco restituiti da {@link #bancoAttivo()}, nell'ordine dell'elenco. */
    private static final List<UUID> ACCOUNT_BANCO = List.of(BANCO_1, BANCO_2);

    @Mock
    private ArchivioAvvisi archivio;
    @Mock
    private DestinatariAvvisi destinatari;
    @Mock
    private UtenzeApi utenze;
    @Mock
    private SegnalazioniApi segnalazioni;
    @Mock
    private ApplicationEventPublisher eventi;

    private ServizioAvvisiOperativi servizio;

    @BeforeEach
    void crea() {
        servizio = new ServizioAvvisiOperativi(archivio, Clock.fixed(ORA, ZoneOffset.UTC), destinatari, utenze,
            segnalazioni, eventi);
    }

    private void bancoAttivo() {
        when(utenze.elencoAccountAttivi(RuoloUtente.BANCO)).thenReturn(List.of(
            new AccountSintetico(BANCO_1, "Banco", RuoloUtente.BANCO, StatoUtenza.ATTIVO),
            new AccountSintetico(BANCO_2, "Secondo account del Banco", RuoloUtente.BANCO, StatoUtenza.ATTIVO)));
    }

    @ParameterizedTest(name = "disponibile {0}: {1}")
    @CsvSource({"true, RISPOSTA_DISPONIBILE", "false, RISPOSTA_NON_DISPONIBILE"})
    @DisplayName("Risposta dell'erogatore: una notifica del suo tipo a ogni account attivo del Banco e a nessun altro")
    void rispostaDellErogatore(boolean disponibile, TipoAvviso tipo) {
        bancoAttivo();

        servizio.avvisaRisposta(PRATICA, disponibile);

        verify(archivio).registraEsito(tipo, PRATICA, ACCOUNT_BANCO, ORA);
        verify(segnalazioni).segnala(Argomento.NOTIFICHE, null, BANCO);
        verifyNoMoreInteractions(archivio);
    }

    @Test
    @DisplayName("Senza account attivi del Banco la risposta non produce notifiche a nessuno")
    void rispostaSenzaBanco() {
        when(utenze.elencoAccountAttivi(RuoloUtente.BANCO)).thenReturn(List.of());

        servizio.avvisaRisposta(PRATICA, true);

        verify(archivio).registraEsito(TipoAvviso.RISPOSTA_DISPONIBILE, PRATICA, List.of(), ORA);
    }

    @Test
    @DisplayName("Rifiuto: la sola OPT richiedente, mai il Banco che rifiuta")
    void rifiuto() {
        servizio.avvisaRifiuto(PRATICA, TITOLARE);

        verify(archivio).registraEsito(TipoAvviso.RICHIESTA_RIFIUTATA, PRATICA, Set.of(TITOLARE), ORA);
        verify(segnalazioni).segnala(Argomento.NOTIFICHE, null, Destinatari.account(TITOLARE));
        verify(eventi).publishEvent(NotificheRegistrate.EVENTO);
        verifyNoInteractions(utenze);
    }

    @Test
    @DisplayName("Accordo confermato: OPT richiedente ed erogatore assegnato, mai il Banco che conferma")
    void accordo() {
        servizio.avvisaAccordo(PRATICA, TITOLARE, EROGATORE);

        verify(archivio).registraEsito(TipoAvviso.ACCORDO_CONFERMATO, PRATICA, Set.of(TITOLARE, EROGATORE), ORA);
        verify(segnalazioni).segnala(Argomento.NOTIFICHE, null, Destinatari.account(TITOLARE, EROGATORE));
        verifyNoInteractions(utenze);
    }

    @Test
    @DisplayName("Annullamento: una notifica per ciascun destinatario scelto dal modulo Richieste, tutte allo stesso istante")
    void annullamento() {
        RichiestaAnnullata annullata = new RichiestaAnnullata(RICHIESTA, MISURA, COMUNE, DestinatarioMisura.PERSONA, ORA.minusSeconds(3600), TITOLARE, null);

        servizio.avvisaAnnullamento(annullata, Set.of(BANCO_1, BANCO_2, EROGATORE));

        verify(archivio).registraAnnullamento(annullata, BANCO_1, ORA);
        verify(archivio).registraAnnullamento(annullata, BANCO_2, ORA);
        verify(archivio).registraAnnullamento(annullata, EROGATORE, ORA);
        verifyNoMoreInteractions(archivio);
        verify(segnalazioni).segnala(Argomento.NOTIFICHE, null, Destinatari.account(Set.of(BANCO_1, BANCO_2,
            EROGATORE)));
    }

    @Test
    @DisplayName("Annullamento senza destinatari: nessuna notifica")
    void annullamentoSenzaDestinatari() {
        RichiestaAnnullata annullata = new RichiestaAnnullata(RICHIESTA, MISURA, COMUNE, DestinatarioMisura.NUCLEO, ORA, TITOLARE, null);

        servizio.avvisaAnnullamento(annullata, Set.of());

        verifyNoInteractions(archivio);
    }

    @Test
    @DisplayName("Nuova richiesta di disponibilità: al solo account interpellato con il contatto")
    void richiestaDiDisponibilita() {
        when(destinatari.riferimento(RICHIESTA, CONTATTO, EROGATORE)).thenReturn(Optional.of(PRATICA));

        servizio.avvisaDisponibilita(RICHIESTA, CONTATTO, EROGATORE);

        verify(archivio).registraDisponibilita(PRATICA, CONTATTO, EROGATORE, ORA);
        verify(segnalazioni).segnala(Argomento.NOTIFICHE, null, Destinatari.account(EROGATORE));
    }

    @Test
    @DisplayName("Contatto ritirato: al solo account interpellato con il contatto")
    void contattoRitirato() {
        when(destinatari.riferimento(RICHIESTA, CONTATTO, EROGATORE)).thenReturn(Optional.of(PRATICA));

        servizio.avvisaRitiro(RICHIESTA, CONTATTO, EROGATORE);

        verify(archivio).registraRitiro(PRATICA, CONTATTO, EROGATORE, ORA);
    }

    @Test
    @DisplayName("Risposta dopo il ritiro: resta una nota del contatto, registrata come risposta tardiva")
    void rispostaTardiva() {
        when(destinatari.riferimento(RICHIESTA, CONTATTO, EROGATORE)).thenReturn(Optional.of(PRATICA));

        servizio.avvisaRispostaTardiva(RICHIESTA, CONTATTO, EROGATORE);

        verify(archivio).registraRispostaTardiva(PRATICA, CONTATTO, EROGATORE, ORA);
        verifyNoMoreInteractions(archivio);
    }

    @Test
    @DisplayName("Un account che non è il destinatario del contatto non riceve l'avviso: riferimenti respinti")
    void destinatarioEstraneoAlContatto() {
        when(destinatari.riferimento(RICHIESTA, CONTATTO, ESTRANEO)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> servizio.avvisaDisponibilita(RICHIESTA, CONTATTO, ESTRANEO))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servizio.avvisaRitiro(RICHIESTA, CONTATTO, ESTRANEO))
            .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(archivio, segnalazioni, eventi);
    }

    @Test
    @DisplayName("Riferimenti mancanti: nessun avviso e nessuna lettura dei destinatari")
    void riferimentiMancanti() {
        assertThatThrownBy(() -> servizio.avvisaDisponibilita(null, CONTATTO, EROGATORE))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servizio.avvisaRitiro(RICHIESTA, null, EROGATORE))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servizio.avvisaRispostaTardiva(RICHIESTA, CONTATTO, null))
            .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(destinatari, archivio, segnalazioni, eventi);
    }

    @Test
    @DisplayName("Proposta di appuntamento dell'erogatore: a ogni account attivo del Banco")
    void propostaAlBanco() {
        bancoAttivo();

        servizio.avvisaTrattativaAlBanco(EventoTrattativa.PROPOSTA, PRATICA);

        verify(archivio).registraEsito(TipoAvviso.PROPOSTA_APPUNTAMENTO, PRATICA, ACCOUNT_BANCO, ORA);
        verifyNoMoreInteractions(archivio);
    }

    @Test
    @DisplayName("Assenso del Banco alla proposta: al solo erogatore, senza leggere gli account del Banco")
    void assensoAllErogatore() {
        servizio.avvisaTrattativaAllErogatore(EventoTrattativa.ASSENSO, PRATICA, EROGATORE);

        verify(archivio).registraEsito(TipoAvviso.PROPOSTA_ACCETTATA, PRATICA, Set.of(EROGATORE), ORA);
        verifyNoMoreInteractions(archivio);
        verifyNoInteractions(utenze);
    }

    @ParameterizedTest(name = "trimestre {0}")
    @ValueSource(ints = {1, 4})
    @DisplayName("Schede complete, valori validi agli estremi: una notifica a ogni account attivo del Banco")
    void schedeComplete(int trimestre) {
        bancoAttivo();

        servizio.notificaSchedeComplete(2026, trimestre);

        verify(archivio).registraSchedeComplete(2026, trimestre, ACCOUNT_BANCO, ORA);
        verify(segnalazioni).segnala(Argomento.NOTIFICHE, null, BANCO);
    }

    @ParameterizedTest(name = "trimestre {0}")
    @ValueSource(ints = {0, 5, -1})
    @DisplayName("Schede complete, valori non validi appena fuori dagli estremi: nessuna notifica")
    void trimestreNonValido(int trimestre) {
        assertThatThrownBy(() -> servizio.notificaSchedeComplete(2026, trimestre))
            .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(archivio, utenze, segnalazioni, eventi);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PassaggioTrimestre.class)
    @DisplayName("Passaggio del trimestre dal servizio della rendicontazione (#566): a ogni account attivo del Banco")
    void passaggioDelTrimestre(PassaggioTrimestre passaggio) {
        bancoAttivo();
        when(archivio.registraPassaggioTrimestre(passaggio.tipo(), 2026, 3, 2, ACCOUNT_BANCO, ORA))
            .thenReturn(true);

        assertThat(servizio.notificaPassaggioTrimestre(passaggio, 2026, 3, 2)).isTrue();

        verify(segnalazioni).segnala(Argomento.NOTIFICHE, null, BANCO);
        verify(eventi).publishEvent(NotificheRegistrate.EVENTO);
    }

    @Test
    @DisplayName("Passaggio già registrato o superato: nessuna notifica nuova, nessuna segnalazione")
    void passaggioGiaRegistrato() {
        bancoAttivo();
        when(archivio.registraPassaggioTrimestre(TipoAvviso.SCHEDE_TRIMESTRE_RIAPERTO, 2026, 3, 1,
            ACCOUNT_BANCO, ORA)).thenReturn(false);

        assertThat(servizio.notificaPassaggioTrimestre(PassaggioTrimestre.RIAPERTO, 2026, 3, 1)).isFalse();

        verifyNoInteractions(segnalazioni, eventi);
    }

    @ParameterizedTest(name = "trimestre {0}, progressivo {1}")
    @CsvSource({"0, 1", "5, 1", "1, 0", "4, -1"})
    @DisplayName("Passaggio con trimestre o progressivo appena fuori dai limiti: nessuna notifica")
    void passaggioNonValido(int trimestre, int progressivo) {
        assertThatThrownBy(() -> servizio.notificaPassaggioTrimestre(PassaggioTrimestre.COMPLETATO, 2026, trimestre,
            progressivo)).isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(archivio, utenze, segnalazioni, eventi);
    }
}
