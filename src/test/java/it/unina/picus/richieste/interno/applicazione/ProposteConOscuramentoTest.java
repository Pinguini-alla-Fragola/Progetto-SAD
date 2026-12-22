package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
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
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.NuovaProposta;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Parte;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Trattativa;
import it.unina.picus.richieste.interno.dominio.CategoriaDatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.DatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.Testo;
import it.unina.picus.richieste.interno.dominio.PreferenzeProposta;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** Le proposte oscurano le preferenze prima di registrarle e non registrano nulla se non possono farlo. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Proposte di appuntamento con le preferenze oscurate")
class ProposteConOscuramentoTest {

    private static final String PREFERENZE = "Citofonare a Mario Rossi";
    private static final PreferenzeProposta OSCURATE =
            PreferenzeProposta.oscurate(PREFERENZE, testo -> "Citofonare a [Persona 1]");
    private static final UUID ID = UUID.randomUUID();
    private static final Instant DATA = Instant.parse("2030-03-14T09:30:00Z");
    private static final Trattativa TRATTATIVA = new Trattativa(ID, Parte.BANCO, true, Modalita.IN_PRESENZA, 1,
            List.of(), Set.of());

    @Mock
    private ServizioProposteAppuntamento servizio;
    @Mock
    private RiconoscimentoDatiPersonali riconoscimento;
    @Mock
    private ServizioPrivacyDescrizioni privacy;

    private final IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private ProposteConOscuramento proposte;

    @BeforeEach
    void crea() {
        proposte = new ProposteConOscuramento(servizio, riconoscimento, privacy);
    }

    private static NuovaProposta proposta(String preferenze) {
        return new NuovaProposta(0, Modalita.IN_PRESENZA, DATA, "Sede di via Roma 1", preferenze);
    }

    private void riconosceUnaPersona() {
        when(riconoscimento.scomponi(PREFERENZE)).thenReturn(List.of(
                new Testo("Citofonare a "), new DatoPersonale(CategoriaDatoPersonale.PERSONA, "p1")));
    }

    @Test
    @DisplayName("Con l'oscuramento attivo registra le preferenze oscurate, dopo i controlli della proposta")
    void proponeConLePreferenzeOscurate() {
        var proposta = proposta(PREFERENZE);
        when(privacy.oscuramentoAttivo()).thenReturn(true);
        riconosceUnaPersona();
        when(servizio.proponi(banco, ID, proposta, OSCURATE, false)).thenReturn(TRATTATIVA);

        assertThat(proposte.proponi(banco, ID, proposta)).isEqualTo(TRATTATIVA);

        var ordine = inOrder(servizio, riconoscimento);
        ordine.verify(servizio).verificaProposta(banco, ID, proposta);
        ordine.verify(riconoscimento).scomponi(PREFERENZE);
        ordine.verify(servizio).proponi(banco, ID, proposta, OSCURATE, false);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", " "})
    @DisplayName("Senza preferenze non interroga né l'impostazione né il servizio")
    void senzaPreferenze(String preferenze) {
        var proposta = proposta(preferenze);
        when(servizio.proponi(banco, ID, proposta, PreferenzeProposta.scritte(preferenze), false))
                .thenReturn(TRATTATIVA);

        assertThat(proposte.proponi(banco, ID, proposta)).isEqualTo(TRATTATIVA);

        verify(servizio, never()).verificaProposta(any(), any(), any());
        verifyNoInteractions(riconoscimento, privacy);
    }

    @Test
    @DisplayName("Senza corpo la proposta arriva al servizio, che la rifiuta, senza oscuramento")
    void senzaCorpo() {
        when(servizio.proponi(banco, ID, null, PreferenzeProposta.scritte(null), false))
                .thenThrow(new DatiRichiestaNonValidiException(Map.of("modalita", "Seleziona la modalità")));

        assertThatThrownBy(() -> proposte.proponi(banco, ID, null)).isInstanceOf(DatiRichiestaNonValidiException.class);

        verifyNoInteractions(riconoscimento, privacy);
    }

    @Test
    @DisplayName("Chi non partecipa alla trattativa è respinto prima che le preferenze arrivino al servizio")
    void terzoRespintoPrimaDellOscuramento() {
        var proposta = proposta(PREFERENZE);
        doThrow(new SecurityException("Solo il Banco e l'erogatore assegnato")).when(servizio)
                .verificaProposta(banco, ID, proposta);

        assertThatThrownBy(() -> proposte.proponi(banco, ID, proposta)).isInstanceOf(SecurityException.class);

        verifyNoInteractions(riconoscimento, privacy);
        verify(servizio, never()).proponi(any(), any(), any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("Una trattativa chiusa o un campo non valido fermano la proposta prima dell'oscuramento")
    void propostaNonAmmessaSenzaServizio() {
        var chiusa = proposta(PREFERENZE);
        doThrow(new ConflittoRichiestaException("Le proposte sono chiuse")).when(servizio)
                .verificaProposta(banco, ID, chiusa);

        assertThatThrownBy(() -> proposte.proponi(banco, ID, chiusa)).isInstanceOf(ConflittoRichiestaException.class);

        verifyNoInteractions(riconoscimento, privacy);
    }

    @Test
    @DisplayName("Servizio non disponibile: nessuna proposta e l'errore resta senza testo")
    void servizioNonDisponibile() {
        var proposta = proposta(PREFERENZE);
        when(privacy.oscuramentoAttivo()).thenReturn(true);
        when(riconoscimento.scomponi(PREFERENZE)).thenThrow(new OscuramentoNonDisponibileException());

        assertThatThrownBy(() -> proposte.proponi(banco, ID, proposta))
                .isInstanceOf(OscuramentoNonDisponibileException.class)
                .hasMessageNotContaining("Mario");

        verify(servizio, never()).proponi(any(), any(), any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("Con l'oscuramento disattivato le preferenze scritte si ricontrollano nella transazione")
    void oscuramentoDisattivato() {
        var proposta = proposta(PREFERENZE);
        when(privacy.oscuramentoAttivo()).thenReturn(false);
        when(servizio.proponi(banco, ID, proposta, PreferenzeProposta.scritte(PREFERENZE), true))
                .thenReturn(TRATTATIVA);

        assertThat(proposte.proponi(banco, ID, proposta)).isEqualTo(TRATTATIVA);

        verifyNoInteractions(riconoscimento);
    }

    @Test
    @DisplayName("Oscuramento riattivato prima del salvataggio in chiaro: registra le preferenze oscurate")
    void oscuramentoRiattivato() {
        var proposta = proposta(PREFERENZE);
        var scritte = PreferenzeProposta.scritte(PREFERENZE);
        when(privacy.oscuramentoAttivo()).thenReturn(false);
        when(servizio.proponi(banco, ID, proposta, scritte, true)).thenThrow(new OscuramentoRiattivatoException());
        riconosceUnaPersona();
        when(servizio.proponi(banco, ID, proposta, OSCURATE, false)).thenReturn(TRATTATIVA);

        assertThat(proposte.proponi(banco, ID, proposta)).isEqualTo(TRATTATIVA);

        var ordine = inOrder(servizio, riconoscimento);
        ordine.verify(servizio).proponi(banco, ID, proposta, scritte, true);
        ordine.verify(riconoscimento).scomponi(PREFERENZE);
        ordine.verify(servizio).proponi(banco, ID, proposta, OSCURATE, false);
    }

    @Test
    @DisplayName("La preparazione oscura subito le preferenze e non registra nulla fino alla registrazione")
    void preparaOscuraPrimaDiRegistrare() {
        var proposta = proposta(PREFERENZE);
        when(privacy.oscuramentoAttivo()).thenReturn(true);
        riconosceUnaPersona();

        var pronta = proposte.prepara(banco, ID, proposta);

        verify(servizio).verificaProposta(banco, ID, proposta);
        verify(riconoscimento).scomponi(PREFERENZE);
        verify(servizio, never()).proponi(any(), any(), any(), any(), anyBoolean());

        when(servizio.proponi(banco, ID, proposta, OSCURATE, false)).thenReturn(TRATTATIVA);
        assertThat(pronta.registra()).isEqualTo(TRATTATIVA);
        verifyNoMoreInteractions(riconoscimento);
    }

    @Test
    @DisplayName("Una proposta preparata in chiaro non si registra se il Banco riattiva l'oscuramento")
    void preparataERiattivato() {
        var proposta = proposta(PREFERENZE);
        when(privacy.oscuramentoAttivo()).thenReturn(false);
        when(servizio.proponi(banco, ID, proposta, PreferenzeProposta.scritte(PREFERENZE), true))
                .thenThrow(new OscuramentoRiattivatoException());

        var pronta = proposte.prepara(banco, ID, proposta);

        assertThatThrownBy(pronta::registra).isInstanceOf(OscuramentoNonDisponibileException.class);
        verifyNoInteractions(riconoscimento);
    }

    @Test
    @DisplayName("Una proposta preparata senza preferenze non interroga né l'impostazione né il servizio")
    void preparataSenzaPreferenze() {
        var proposta = proposta(null);
        when(servizio.proponi(banco, ID, proposta, PreferenzeProposta.scritte(null), false)).thenReturn(TRATTATIVA);

        assertThat(proposte.prepara(banco, ID, proposta).registra()).isEqualTo(TRATTATIVA);

        verifyNoInteractions(riconoscimento, privacy);
    }

    @Test
    @DisplayName("Consultazione e assenso passano al servizio senza oscuramento")
    void consultazioneEAssenso() {
        when(servizio.consulta(banco, ID)).thenReturn(TRATTATIVA);
        when(servizio.assenti(banco, ID, 2)).thenReturn(TRATTATIVA);

        assertThat(proposte.consulta(banco, ID)).isEqualTo(TRATTATIVA);
        assertThat(proposte.assenti(banco, ID, 2)).isEqualTo(TRATTATIVA);

        verifyNoInteractions(riconoscimento, privacy);
    }
}
