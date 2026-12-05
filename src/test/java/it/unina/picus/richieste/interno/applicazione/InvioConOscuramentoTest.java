package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.api.RichiestaNonRegistrataException;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.interno.dominio.CategoriaDatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.DatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.Testo;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

/** #257: l'invio oscura la descrizione prima della registrazione e non registra nulla se non può farlo. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Invio con la descrizione oscurata")
class InvioConOscuramentoTest {

    private static final String DESCRIZIONE = "La misura serve a Mario Rossi per il trasporto";
    private static final UUID RIFERIMENTO = UUID.randomUUID();

    @Mock
    private ServizioInvioRichieste servizio;
    @Mock
    private RiconoscimentoDatiPersonali riconoscimento;

    private final IdentitaAutenticata opt = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);
    private InvioConOscuramento invio;

    @BeforeEach
    void crea() {
        invio = new InvioConOscuramento(servizio, riconoscimento);
    }

    private static DatiInvio dati(String descrizione) {
        return new DatiInvio(1, TipoDestinatario.PERSONA, " napoli ", descrizione);
    }

    @Test
    @DisplayName("Registra i dati normalizzati con la descrizione oscurata")
    void registraLaDescrizioneOscurata() {
        when(riconoscimento.scomponi(DESCRIZIONE)).thenReturn(List.of(new Testo("La misura serve a "),
                new DatoPersonale(CategoriaDatoPersonale.PERSONA, "p1"), new Testo(" per il trasporto")));
        var sintesi = new RichiestaSintesi(UUID.randomUUID(), Instant.EPOCH, 1, "M01", StatoRichiesta.CREATA);
        when(servizio.registra(eq(opt), any(), eq(RIFERIMENTO))).thenReturn(sintesi);

        assertThat(invio.invia(opt, dati("  " + DESCRIZIONE + "  "), RIFERIMENTO)).isEqualTo(sintesi);

        var registrati = ArgumentCaptor.forClass(DatiInvio.class);
        verify(servizio).registra(eq(opt), registrati.capture(), eq(RIFERIMENTO));
        assertThat(registrati.getValue()).isEqualTo(
                new DatiInvio(1, TipoDestinatario.PERSONA, "napoli", "La misura serve a [Persona 1] per il trasporto"));
    }

    @Test
    @DisplayName("Una descrizione lunga 1000 caratteri può superare il limite dopo l'oscuramento")
    void segnapostoOltreIlLimite() {
        String descrizione = "x".repeat(995) + "Al Bo";
        when(riconoscimento.scomponi(descrizione)).thenReturn(List.of(new Testo(descrizione.substring(0, 995)),
                new DatoPersonale(CategoriaDatoPersonale.PERSONA, "p1")));

        invio.invia(opt, dati(descrizione), null);

        var registrati = ArgumentCaptor.forClass(DatiInvio.class);
        verify(servizio).registra(eq(opt), registrati.capture(), eq(null));
        assertThat(registrati.getValue().description()).hasSizeGreaterThan(1000).endsWith("[Persona 1]");
    }

    @Test
    @DisplayName("Senza descrizione il riconoscimento non è interrogato")
    void senzaDescrizione() {
        invio.invia(opt, dati("   "), null);

        verifyNoInteractions(riconoscimento);
        verify(servizio).registra(opt, new DatiInvio(1, TipoDestinatario.PERSONA, "napoli", null), null);
    }

    @Test
    @DisplayName("Riconoscimento non disponibile: nessuna registrazione e rifiuto certo")
    void nonDisponibile() {
        when(riconoscimento.scomponi(DESCRIZIONE)).thenThrow(new OscuramentoNonDisponibileException());

        assertThatThrownBy(() -> invio.invia(opt, dati(DESCRIZIONE), RIFERIMENTO))
                .isInstanceOf(RichiestaNonRegistrataException.class)
                .hasMessageNotContaining("Mario");
        verify(servizio).invioRegistrato(opt, RIFERIMENTO);
        verifyNoMoreInteractions(servizio);
    }

    @Test
    @DisplayName("Riconoscimento non disponibile su un riferimento già registrato: errore generico")
    void nonDisponibileDopoUnInvioRegistrato() {
        when(riconoscimento.scomponi(DESCRIZIONE)).thenThrow(new OscuramentoNonDisponibileException());
        when(servizio.invioRegistrato(opt, RIFERIMENTO)).thenReturn(true);

        assertThatThrownBy(() -> invio.invia(opt, dati(DESCRIZIONE), RIFERIMENTO))
                .isExactlyInstanceOf(OscuramentoNonDisponibileException.class);
        verify(servizio, never()).registra(any(), any(), any());
    }

    @Test
    @DisplayName("Accesso e forma dei dati si controllano prima di inviare il testo al riconoscimento")
    void controlliPrima() {
        var banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);

        assertThatThrownBy(() -> invio.invia(banco, dati(DESCRIZIONE), null))
                .isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> invio.invia(opt, dati("a".repeat(1001)), null))
                .isInstanceOf(DatiRichiestaNonValidiException.class);
        verifyNoInteractions(riconoscimento, servizio);
    }
}
