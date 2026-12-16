package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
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

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.api.PraticaCambiataException;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.CategoriaDatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.DatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.Testo;
import it.unina.picus.richieste.interno.dominio.MotivoAnnullamento;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** #257: l'annullamento oscura il motivo prima di registrarlo e non annulla nulla se non può farlo. */
@Tag("unit")
@Tag("task-553")
@ExtendWith(MockitoExtension.class)
@DisplayName("Annullamento con il motivo oscurato")
class AnnullamentoConOscuramentoTest {

    private static final String MOTIVO = "Mario Rossi ha rinunciato";
    private static final MotivoAnnullamento OSCURATO =
            MotivoAnnullamento.oscurato(MOTIVO, testo -> "[Persona 1] ha rinunciato");
    private static final UUID ID = UUID.randomUUID();
    private static final Set<StatoRichiesta> VISTI = Set.of(StatoRichiesta.PRESA_IN_CARICO);
    private static final RichiestaSintesi SINTESI = new RichiestaSintesi(ID, Instant.EPOCH, 1, "M01",
            StatoRichiesta.ANNULLATA, "Annullata", false, 0);

    @Mock
    private ServizioAnnullamentoRichieste servizio;
    @Mock
    private RiconoscimentoDatiPersonali riconoscimento;
    @Mock
    private ServizioPrivacyDescrizioni privacy;

    private final IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private AnnullamentoConOscuramento annullamento;

    @BeforeEach
    void crea() {
        annullamento = new AnnullamentoConOscuramento(servizio, riconoscimento, privacy);
    }

    private void riconosceUnaPersona() {
        when(riconoscimento.scomponi(MOTIVO)).thenReturn(List.of(
                new DatoPersonale(CategoriaDatoPersonale.PERSONA, "p1"), new Testo(" ha rinunciato")));
    }

    @Test
    @DisplayName("Con l'oscuramento attivo annulla con il motivo oscurato, dopo il controllo di accesso")
    void annullaConIlMotivoOscurato() {
        when(servizio.registraIlMotivo(banco, ID, VISTI)).thenReturn(true);
        when(privacy.oscuramentoAttivo()).thenReturn(true);
        riconosceUnaPersona();
        when(servizio.annulla(banco, ID, OSCURATO, false, VISTI)).thenReturn(SINTESI);

        assertThat(annullamento.annullaRichiesta(banco, ID, MOTIVO, VISTI)).isEqualTo(SINTESI);

        var ordine = inOrder(servizio, riconoscimento);
        ordine.verify(servizio).registraIlMotivo(banco, ID, VISTI);
        ordine.verify(riconoscimento).scomponi(MOTIVO);
        ordine.verify(servizio).annulla(banco, ID, OSCURATO, false, VISTI);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", " "})
    @DisplayName("Senza motivo non interroga né l'impostazione né il servizio")
    void senzaMotivo(String motivo) {
        when(servizio.annulla(banco, ID, MotivoAnnullamento.scritto(motivo), false, null)).thenReturn(SINTESI);

        assertThat(annullamento.annullaRichiesta(banco, ID, motivo, null)).isEqualTo(SINTESI);

        verify(servizio, never()).registraIlMotivo(any(), any(), any());
        verifyNoInteractions(riconoscimento, privacy);
    }

    @Test
    @DisplayName("Su una pratica già Annullata il motivo è ignorato: nessun oscuramento")
    void ripetizioneSenzaOscuramento() {
        when(servizio.registraIlMotivo(banco, ID, VISTI)).thenReturn(false);
        when(servizio.annulla(banco, ID, MotivoAnnullamento.scritto(MOTIVO), false, VISTI)).thenReturn(SINTESI);

        assertThat(annullamento.annullaRichiesta(banco, ID, MOTIVO, VISTI)).isEqualTo(SINTESI);

        verifyNoInteractions(riconoscimento, privacy);
    }

    @Test
    @DisplayName("Un account senza permesso riceve il rifiuto prima che il motivo arrivi al servizio")
    void accessoNegatoPrimaDellOscuramento() {
        when(servizio.registraIlMotivo(banco, ID, VISTI))
                .thenThrow(new AccessoNegatoException("Annullamento non consentito"));

        assertThatThrownBy(() -> annullamento.annullaRichiesta(banco, ID, MOTIVO, VISTI))
                .isInstanceOf(AccessoNegatoException.class);

        verifyNoInteractions(riconoscimento, privacy);
        verify(servizio, never()).annulla(any(), any(), any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("Pratica cambiata dopo la lettura: conflitto prima di oscurare il motivo")
    void praticaCambiataPrimaDellOscuramento() {
        when(servizio.registraIlMotivo(banco, ID, VISTI)).thenThrow(new PraticaCambiataException());

        assertThatThrownBy(() -> annullamento.annullaRichiesta(banco, ID, MOTIVO, VISTI))
                .isInstanceOf(PraticaCambiataException.class);

        verifyNoInteractions(riconoscimento, privacy);
        verify(servizio, never()).annulla(any(), any(), any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("Servizio non disponibile: nessun annullamento e l'errore resta senza testo")
    void servizioNonDisponibile() {
        when(servizio.registraIlMotivo(banco, ID, VISTI)).thenReturn(true);
        when(privacy.oscuramentoAttivo()).thenReturn(true);
        when(riconoscimento.scomponi(MOTIVO)).thenThrow(new OscuramentoNonDisponibileException());

        assertThatThrownBy(() -> annullamento.annullaRichiesta(banco, ID, MOTIVO, VISTI))
                .isInstanceOf(OscuramentoNonDisponibileException.class)
                .hasMessageNotContaining("Mario");

        verify(servizio, never()).annulla(any(), any(), any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("Se l'oscuramento torna attivo e il servizio fallisce, il motivo non viene salvato in chiaro")
    void riattivazioneConServizioIndisponibile() {
        when(servizio.registraIlMotivo(banco, ID, VISTI)).thenReturn(true);
        when(privacy.oscuramentoAttivo()).thenReturn(false);
        when(servizio.annulla(banco, ID, MotivoAnnullamento.scritto(MOTIVO), true, VISTI))
                .thenThrow(new OscuramentoRiattivatoException());
        when(riconoscimento.scomponi(MOTIVO)).thenThrow(new OscuramentoNonDisponibileException());

        assertThatThrownBy(() -> annullamento.annullaRichiesta(banco, ID, MOTIVO, VISTI))
                .isInstanceOf(OscuramentoNonDisponibileException.class)
                .hasMessageNotContaining(MOTIVO);

        verify(servizio, never()).annulla(eq(banco), eq(ID), any(), eq(false), eq(VISTI));
    }

    @Test
    @DisplayName("Un motivo troppo lungo è rifiutato senza interrogare il servizio")
    void troppoLungoSenzaServizio() {
        when(servizio.registraIlMotivo(banco, ID, VISTI)).thenReturn(true);
        when(privacy.oscuramentoAttivo()).thenReturn(true);

        assertThatThrownBy(() -> annullamento.annullaRichiesta(banco, ID, "x".repeat(501), VISTI))
                .isInstanceOf(DatiRichiestaNonValidiException.class);

        verifyNoInteractions(riconoscimento);
        verify(servizio, never()).annulla(any(), any(), any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("Con l'oscuramento disattivato il motivo scritto si ricontrolla nella transazione")
    void oscuramentoDisattivato() {
        when(servizio.registraIlMotivo(banco, ID, VISTI)).thenReturn(true);
        when(privacy.oscuramentoAttivo()).thenReturn(false);
        when(servizio.annulla(banco, ID, MotivoAnnullamento.scritto(MOTIVO), true, VISTI)).thenReturn(SINTESI);

        assertThat(annullamento.annullaRichiesta(banco, ID, MOTIVO, VISTI)).isEqualTo(SINTESI);

        verifyNoInteractions(riconoscimento);
    }

    @Test
    @DisplayName("Oscuramento riattivato prima del salvataggio in chiaro: annulla con il motivo oscurato")
    void oscuramentoRiattivato() {
        when(servizio.registraIlMotivo(banco, ID, VISTI)).thenReturn(true);
        when(privacy.oscuramentoAttivo()).thenReturn(false);
        when(servizio.annulla(banco, ID, MotivoAnnullamento.scritto(MOTIVO), true, VISTI))
                .thenThrow(new OscuramentoRiattivatoException());
        riconosceUnaPersona();
        when(servizio.annulla(banco, ID, OSCURATO, false, VISTI)).thenReturn(SINTESI);

        assertThat(annullamento.annullaRichiesta(banco, ID, MOTIVO, VISTI)).isEqualTo(SINTESI);

        var ordine = inOrder(servizio, riconoscimento);
        ordine.verify(servizio).annulla(banco, ID, MotivoAnnullamento.scritto(MOTIVO), true, VISTI);
        ordine.verify(riconoscimento).scomponi(MOTIVO);
        ordine.verify(servizio).annulla(eq(banco), eq(ID), eq(OSCURATO), eq(false), eq(VISTI));
    }
}
