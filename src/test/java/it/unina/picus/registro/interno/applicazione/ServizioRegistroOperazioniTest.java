package it.unina.picus.registro.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.registro.interno.applicazione.ArchivioRegistro.VoceArchiviata;
import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.FiltroRegistro;
import it.unina.picus.registro.interno.dominio.PeriodoDiConservazione;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di unità della #376 sul servizio del registro (story #373, criteri 1, 5 e 6), con archivio e nomi degli
 * account sostituiti da mock.
 *
 * Classi di equivalenza su chi consulta (Banco, OPT, Operatore, nessuna identità), sui criteri (possibili o
 * impossibili) e sulle voci (con account noto, con account non più esistente, senza account).
 */
@ExtendWith(MockitoExtension.class)
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Servizio del registro delle operazioni")
class ServizioRegistroOperazioniTest {

    private static final Instant ISTANTE = Instant.parse("2026-12-10T09:00:00Z");
    private static final UUID ACCOUNT_BANCO = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID OPT = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID OPERATORE = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(ACCOUNT_BANCO, RuoloUtente.BANCO);
    private static final Paginazione PRIMA_PAGINA = new Paginazione(0, 20);

    @Mock
    private ArchivioRegistro archivio;
    @Mock
    private NomiAccountApi nomi;
    @Mock
    private SegnalazioniApi segnalazioni;

    private ServizioRegistroOperazioni servizio;

    @BeforeEach
    void crea() {
        servizio = new ServizioRegistroOperazioni(archivio, nomi, new PeriodoDiConservazione(6), segnalazioni);
    }

    private static VoceArchiviata archiviata(long id, UUID account, RuoloUtente ruolo) {
        return new VoceArchiviata(id, new VoceRegistro(ISTANTE.minusSeconds(id), "ACCESSO",
            account == null ? EsitoOperazione.NEGATA : EsitoOperazione.RIUSCITA, account, ruolo,
            "127.0.0.1", null));
    }

    @Test
    @DisplayName("La scrittura aggiunge la voce all'archivio così com'è e poi avvisa le pagine del Banco")
    void registra() {
        VoceRegistro voce = new VoceRegistro(ISTANTE, "ACCESSO", EsitoOperazione.RIUSCITA, OPT, RuoloUtente.OPT,
            "127.0.0.1", null);

        servizio.registra(voce);

        InOrder ordine = inOrder(archivio, segnalazioni);
        ordine.verify(archivio).aggiungi(voce);
        ordine.verify(segnalazioni).segnalaSalvato(Argomento.REGISTRO, null, Destinatari.ruolo(RuoloUtente.BANCO));
    }

    @Test
    @DisplayName("L'avviso di una voce nuova va solo alle pagine del Banco e non nomina risorse né account")
    void avvisoSoloAlBanco() {
        servizio.registra(new VoceRegistro(ISTANTE, "OPT_REVOCA", EsitoOperazione.NEGATA, OPT, RuoloUtente.OPT,
            "127.0.0.1", "42"));

        verify(segnalazioni).segnalaSalvato(Argomento.REGISTRO, null,
            new Destinatari(Set.of(RuoloUtente.BANCO), Set.of()));
    }

    @Test
    @DisplayName("Se la voce non si salva non parte nessun avviso")
    void nessunAvvisoSenzaVoce() {
        VoceRegistro voce = new VoceRegistro(ISTANTE, "ACCESSO", EsitoOperazione.NEGATA, null, null, null, null);
        doThrow(new IllegalStateException("database non raggiungibile")).when(archivio).aggiungi(voce);

        assertThatThrownBy(() -> servizio.registra(voce)).isInstanceOf(IllegalStateException.class);

        verify(segnalazioni, never()).segnalaSalvato(any(), any(), any());
    }

    @Test
    @DisplayName("Il Banco legge una pagina con il nome di ogni account, letti tutti insieme")
    void bancoLeggeConINomi() {
        List<VoceArchiviata> voci = List.of(archiviata(3, OPT, RuoloUtente.OPT),
            archiviata(2, OPERATORE, RuoloUtente.OPERATORE), archiviata(1, OPT, RuoloUtente.OPT));
        when(archivio.cerca(FiltroRegistro.TUTTO, PRIMA_PAGINA)).thenReturn(voci);
        when(nomi.nomiVisualizzati(Set.of(OPT, OPERATORE)))
            .thenReturn(Map.of(OPT, "OPT Aurora", OPERATORE, "Mario Bianchi"));

        Pagina<VoceConsultata> letta = servizio.consulta(BANCO, FiltroRegistro.TUTTO, PRIMA_PAGINA);

        assertThat(letta.elementi()).extracting(VoceConsultata::id, VoceConsultata::nomeAccount)
            .containsExactly(tuple(3L, "OPT Aurora"), tuple(2L, "Mario Bianchi"), tuple(1L, "OPT Aurora"));
        assertThat(letta.totale()).isEqualTo(3);
        verify(nomi).nomiVisualizzati(Set.of(OPT, OPERATORE));
    }

    @Test
    @DisplayName("Ogni voce consultata riporta istante, operazione, esito, account, ruolo, IP e risorsa")
    void campiDellaVoce() {
        VoceRegistro voce = new VoceRegistro(ISTANTE, "OPT_REVOCA", EsitoOperazione.CONFLITTO, ACCOUNT_BANCO,
            RuoloUtente.BANCO, "203.0.113.7", "42");
        when(archivio.cerca(FiltroRegistro.TUTTO, PRIMA_PAGINA)).thenReturn(List.of(new VoceArchiviata(9, voce)));
        when(nomi.nomiVisualizzati(Set.of(ACCOUNT_BANCO))).thenReturn(Map.of(ACCOUNT_BANCO, "Banco"));

        assertThat(servizio.consulta(BANCO, FiltroRegistro.TUTTO, PRIMA_PAGINA).elementi())
            .containsExactly(new VoceConsultata(9, ISTANTE, "OPT_REVOCA", EsitoOperazione.CONFLITTO,
                ACCOUNT_BANCO, "Banco", RuoloUtente.BANCO, "203.0.113.7", "42"));
    }

    @Test
    @DisplayName("Una voce senza account non chiede nomi; un account non più esistente resta senza nome")
    void senzaAccountOAccountRimosso() {
        when(archivio.cerca(FiltroRegistro.TUTTO, PRIMA_PAGINA))
            .thenReturn(List.of(archiviata(2, null, null), archiviata(1, OPT, RuoloUtente.OPT)));
        when(nomi.nomiVisualizzati(Set.of(OPT))).thenReturn(Map.of());

        List<VoceConsultata> voci = servizio.consulta(BANCO, FiltroRegistro.TUTTO, PRIMA_PAGINA).elementi();

        assertThat(voci).extracting(VoceConsultata::accountId, VoceConsultata::nomeAccount)
            .containsExactly(tuple(null, null), tuple(OPT, null));
    }

    @Test
    @DisplayName("Una pagina di sole voci senza account non interroga i nomi")
    void nessunNomeDaLeggere() {
        when(archivio.cerca(FiltroRegistro.TUTTO, PRIMA_PAGINA)).thenReturn(List.of(archiviata(1, null, null)));

        servizio.consulta(BANCO, FiltroRegistro.TUTTO, PRIMA_PAGINA);

        verifyNoInteractions(nomi);
    }

    @Test
    @DisplayName("Una pagina piena dopo la prima chiede il totale all'archivio con gli stessi criteri")
    void totaleDallArchivio() {
        FiltroRegistro filtro = new FiltroRegistro(null, null, Set.of("ACCESSO"), null, null, null);
        Paginazione seconda = new Paginazione(1, 2);
        when(archivio.cerca(filtro, seconda)).thenReturn(List.of(archiviata(4, null, null), archiviata(3, null, null)));
        when(archivio.conta(filtro)).thenReturn(7L);

        Pagina<VoceConsultata> letta = servizio.consulta(BANCO, filtro, seconda);

        assertThat(letta).extracting(Pagina::pagina, Pagina::dimensione, Pagina::totale).containsExactly(1, 2, 7L);
    }

    @Test
    @DisplayName("Con criteri impossibili la pagina è vuota senza interrogare l'archivio")
    void criteriImpossibili() {
        FiltroRegistro impossibile = new FiltroRegistro(null, null, Set.of(), null, null, null);

        Pagina<VoceConsultata> letta = servizio.consulta(BANCO, impossibile, PRIMA_PAGINA);

        assertThat(letta.elementi()).isEmpty();
        assertThat(letta.totale()).isZero();
        verifyNoInteractions(archivio, nomi);
    }

    @ParameterizedTest(name = "{0} non legge il registro")
    @EnumSource(value = RuoloUtente.class, names = {"OPT", "OPERATORE"})
    @DisplayName("OPT e Operatori ricevono un diniego e l'archivio non viene letto")
    void altriRuoliNegati(RuoloUtente ruolo) {
        IdentitaAutenticata attore = new IdentitaAutenticata(OPT, ruolo);

        assertThatThrownBy(() -> servizio.consulta(attore, FiltroRegistro.TUTTO, Paginazione.PRIMA))
            .isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(archivio, nomi);
    }

    @Test
    @DisplayName("Senza identità il registro non si legge")
    void senzaIdentita() {
        assertThatThrownBy(() -> servizio.consulta(null, FiltroRegistro.TUTTO, Paginazione.PRIMA))
            .isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(archivio, nomi, segnalazioni);
    }

    @Test
    @DisplayName("Il periodo di conservazione mostrato è quello configurato")
    void mesiDiConservazione() {
        assertThat(servizio.mesiDiConservazione()).isEqualTo(6);
        assertThat(new ServizioRegistroOperazioni(archivio, nomi, new PeriodoDiConservazione(12),
            segnalazioni)
            .mesiDiConservazione()).isEqualTo(12);
    }
}
