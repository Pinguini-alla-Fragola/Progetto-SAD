package it.unina.picus.registro.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);

    @Mock
    private ArchivioRegistro archivio;
    @Mock
    private NomiAccountApi nomi;

    private ServizioRegistroOperazioni servizio;

    @BeforeEach
    void crea() {
        servizio = new ServizioRegistroOperazioni(archivio, nomi, new PeriodoDiConservazione(6));
    }

    private static VoceArchiviata archiviata(long id, UUID account, RuoloUtente ruolo) {
        return new VoceArchiviata(id, new VoceRegistro(ISTANTE.minusSeconds(id), "ACCESSO",
                account == null ? EsitoOperazione.NEGATA : EsitoOperazione.RIUSCITA, account, ruolo,
                "127.0.0.1", null));
    }

    @Test
    @DisplayName("La scrittura aggiunge la voce all'archivio così com'è")
    void registra() {
        VoceRegistro voce = new VoceRegistro(ISTANTE, "ACCESSO", EsitoOperazione.RIUSCITA, UUID.randomUUID(),
                RuoloUtente.OPT, "127.0.0.1", null);

        servizio.registra(voce);

        verify(archivio).aggiungi(voce);
    }

    @Test
    @DisplayName("Il Banco legge una pagina con il nome di ogni account, letti tutti insieme")
    void bancoLeggeConINomi() {
        UUID opt = UUID.randomUUID();
        UUID operatore = UUID.randomUUID();
        Paginazione pagina = new Paginazione(0, 20);
        List<VoceArchiviata> voci = List.of(archiviata(3, opt, RuoloUtente.OPT),
                archiviata(2, operatore, RuoloUtente.OPERATORE), archiviata(1, opt, RuoloUtente.OPT));
        when(archivio.cerca(FiltroRegistro.TUTTO, pagina)).thenReturn(voci);
        when(nomi.nomiVisualizzati(Set.of(opt, operatore))).thenReturn(Map.of(opt, "OPT Aurora", operatore,
                "Mario Bianchi"));

        Pagina<VoceConsultata> letta = servizio.consulta(BANCO, FiltroRegistro.TUTTO, pagina);

        assertThat(letta.elementi()).extracting(VoceConsultata::id).containsExactly(3L, 2L, 1L);
        assertThat(letta.elementi()).extracting(VoceConsultata::nomeAccount)
                .containsExactly("OPT Aurora", "Mario Bianchi", "OPT Aurora");
        assertThat(letta.totale()).isEqualTo(3);
        verify(nomi).nomiVisualizzati(Set.of(opt, operatore));
    }

    @Test
    @DisplayName("Ogni voce consultata riporta istante, operazione, esito, account, ruolo, IP e risorsa")
    void campiDellaVoce() {
        UUID account = UUID.randomUUID();
        Paginazione pagina = new Paginazione(0, 20);
        VoceRegistro voce = new VoceRegistro(ISTANTE, "OPT_REVOCA", EsitoOperazione.CONFLITTO, account,
                RuoloUtente.BANCO, "203.0.113.7", "42");
        when(archivio.cerca(FiltroRegistro.TUTTO, pagina)).thenReturn(List.of(new VoceArchiviata(9, voce)));
        when(nomi.nomiVisualizzati(Set.of(account))).thenReturn(Map.of(account, "Banco"));

        VoceConsultata letta = servizio.consulta(BANCO, FiltroRegistro.TUTTO, pagina).elementi().getFirst();

        assertThat(letta).isEqualTo(new VoceConsultata(9, ISTANTE, "OPT_REVOCA", EsitoOperazione.CONFLITTO,
                account, "Banco", RuoloUtente.BANCO, "203.0.113.7", "42"));
    }

    @Test
    @DisplayName("Una voce senza account non chiede nomi; un account non più esistente resta senza nome")
    void senzaAccountOAccountRimosso() {
        UUID rimosso = UUID.randomUUID();
        Paginazione pagina = new Paginazione(0, 20);
        when(archivio.cerca(FiltroRegistro.TUTTO, pagina))
                .thenReturn(List.of(archiviata(2, null, null), archiviata(1, rimosso, RuoloUtente.OPT)));
        when(nomi.nomiVisualizzati(Set.of(rimosso))).thenReturn(Map.of());

        List<VoceConsultata> voci = servizio.consulta(BANCO, FiltroRegistro.TUTTO, pagina).elementi();

        assertThat(voci.get(0).accountId()).isNull();
        assertThat(voci.get(0).nomeAccount()).isNull();
        assertThat(voci.get(1).accountId()).isEqualTo(rimosso);
        assertThat(voci.get(1).nomeAccount()).isNull();
    }

    @Test
    @DisplayName("Una pagina di sole voci senza account non interroga i nomi")
    void nessunNomeDaLeggere() {
        Paginazione pagina = new Paginazione(0, 20);
        when(archivio.cerca(FiltroRegistro.TUTTO, pagina)).thenReturn(List.of(archiviata(1, null, null)));

        servizio.consulta(BANCO, FiltroRegistro.TUTTO, pagina);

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

        assertThat(letta.pagina()).isEqualTo(1);
        assertThat(letta.dimensione()).isEqualTo(2);
        assertThat(letta.totale()).isEqualTo(7);
    }

    @Test
    @DisplayName("Con criteri impossibili la pagina è vuota senza interrogare l'archivio")
    void criteriImpossibili() {
        FiltroRegistro impossibile = new FiltroRegistro(null, null, Set.of(), null, null, null);
        Paginazione pagina = new Paginazione(0, 20);

        Pagina<VoceConsultata> letta = servizio.consulta(BANCO, impossibile, pagina);

        assertThat(letta.elementi()).isEmpty();
        assertThat(letta.totale()).isZero();
        verifyNoInteractions(archivio, nomi);
    }

    @ParameterizedTest(name = "{0} non legge il registro")
    @EnumSource(value = RuoloUtente.class, names = {"OPT", "OPERATORE"})
    @DisplayName("OPT e Operatori ricevono un diniego e l'archivio non viene letto")
    void altriRuoliNegati(RuoloUtente ruolo) {
        IdentitaAutenticata attore = new IdentitaAutenticata(UUID.randomUUID(), ruolo);

        assertThatThrownBy(() -> servizio.consulta(attore, FiltroRegistro.TUTTO, Paginazione.PRIMA))
                .isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(archivio, nomi);
    }

    @Test
    @DisplayName("Senza identità il registro non si legge")
    void senzaIdentita() {
        assertThatThrownBy(() -> servizio.consulta(null, FiltroRegistro.TUTTO, Paginazione.PRIMA))
                .isInstanceOf(AccessoNegatoException.class);
        verify(archivio, never()).cerca(any(), any());
    }

    @Test
    @DisplayName("Il periodo di conservazione mostrato è quello configurato")
    void mesiDiConservazione() {
        assertThat(servizio.mesiDiConservazione()).isEqualTo(6);
        assertThat(new ServizioRegistroOperazioni(archivio, nomi, new PeriodoDiConservazione(12))
                .mesiDiConservazione()).isEqualTo(12);
    }
}