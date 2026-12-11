package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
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
import it.unina.picus.richieste.interno.dominio.ImprontaDescrizione;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** #257: l'invio oscura la descrizione prima della registrazione e non registra nulla se non può farlo. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Invio con la descrizione oscurata")
class InvioConOscuramentoTest {

    private static final String DESCRIZIONE = "La misura serve a Mario Rossi per il trasporto";
    private static final UUID RIFERIMENTO = UUID.randomUUID();
    private static final UUID OPT_ID = UUID.randomUUID();
    private static final String CHIAVE = "chiave di prova lunga almeno 32 byte";
    /** Lunghezza massima della descrizione scritta dalla OPT. */
    private static final int LUNGHEZZA_MASSIMA = 1000;

    @Mock
    private ServizioInvioRichieste servizio;
    @Mock
    private RiconoscimentoDatiPersonali riconoscimento;
    @Mock
    private ServizioPrivacyDescrizioni privacy;

    private final IdentitaAutenticata opt = new IdentitaAutenticata(OPT_ID, RuoloUtente.OPT);
    private final ImpronteDescrizioni impronte = new ImpronteDescrizioni(CHIAVE);
    private InvioConOscuramento invio;

    @BeforeEach
    void crea() {
        invio = new InvioConOscuramento(servizio, riconoscimento, impronte, privacy);
    }

    private static DatiInvio dati(String descrizione) {
        return new DatiInvio(1, TipoDestinatario.PERSONA, " napoli ", descrizione);
    }

    @Test
    @DisplayName("Registra i dati normalizzati con la descrizione oscurata")
    void registraLaDescrizioneOscurata() {
        when(privacy.oscuramentoAttivo()).thenReturn(true);
        when(riconoscimento.scomponi(DESCRIZIONE)).thenReturn(List.of(new Testo("La misura serve a "),
                new DatoPersonale(CategoriaDatoPersonale.PERSONA, "p1"), new Testo(" per il trasporto")));
        var sintesi = new RichiestaSintesi(UUID.randomUUID(), Instant.EPOCH, 1, "M01", StatoRichiesta.CREATA, "Creata", false, 0);
        when(servizio.registra(eq(opt), any(), any(), eq(RIFERIMENTO))).thenReturn(sintesi);

        assertThat(invio.invia(opt, dati("  " + DESCRIZIONE + "  "), RIFERIMENTO)).isEqualTo(sintesi);

        var registrati = ArgumentCaptor.forClass(DatiInvio.class);
        verify(servizio).registra(eq(opt), registrati.capture(), eq(new DescrizioneScritta(DESCRIZIONE,
                impronte.di(opt.accountId(), RIFERIMENTO, DESCRIZIONE), false)), eq(RIFERIMENTO));
        assertThat(registrati.getValue()).isEqualTo(
                new DatiInvio(1, TipoDestinatario.PERSONA, "napoli", "La misura serve a [Persona 1] per il trasporto"));
    }

    @Test
    @DisplayName("Una descrizione lunga 1000 caratteri può superare il limite dopo l'oscuramento")
    void segnapostoOltreIlLimite() {
        String descrizione = "x".repeat(LUNGHEZZA_MASSIMA - 5) + "Al Bo";
        when(privacy.oscuramentoAttivo()).thenReturn(true);
        when(riconoscimento.scomponi(descrizione)).thenReturn(List.of(new Testo(descrizione.substring(0, 995)),
                new DatoPersonale(CategoriaDatoPersonale.PERSONA, "p1")));

        invio.invia(opt, dati(descrizione), null);

        var registrati = ArgumentCaptor.forClass(DatiInvio.class);
        verify(servizio).registra(eq(opt), registrati.capture(), eq(new DescrizioneScritta(descrizione, null, false)),
                eq(null));
        assertThat(registrati.getValue().description()).hasSizeGreaterThan(LUNGHEZZA_MASSIMA).endsWith("[Persona 1]");
    }

    @Test
    @DisplayName("Senza descrizione il riconoscimento non è interrogato")
    void senzaDescrizione() {
        invio.invia(opt, dati("   "), null);

        verifyNoInteractions(riconoscimento, privacy);
        verify(servizio).registra(opt, new DatiInvio(1, TipoDestinatario.PERSONA, "napoli", null),
                new DescrizioneScritta(null, null, false), null);
    }

    @Test
    @DisplayName("Riconoscimento non disponibile: nessuna registrazione e rifiuto certo")
    void nonDisponibile() {
        when(privacy.oscuramentoAttivo()).thenReturn(true);
        when(riconoscimento.scomponi(DESCRIZIONE)).thenThrow(new OscuramentoNonDisponibileException());
        when(servizio.rifiutaInvio(opt, RIFERIMENTO)).thenReturn(true);

        assertThatThrownBy(() -> invio.invia(opt, dati(DESCRIZIONE), RIFERIMENTO))
                .isInstanceOf(RichiestaNonRegistrataException.class)
                .hasMessageNotContaining("Mario");
        verify(servizio).rifiutaInvio(opt, RIFERIMENTO);
        verifyNoMoreInteractions(servizio);
    }

    @Test
    @DisplayName("Riconoscimento non disponibile su un riferimento già registrato: errore generico")
    void nonDisponibileDopoUnInvioRegistrato() {
        when(privacy.oscuramentoAttivo()).thenReturn(true);
        when(riconoscimento.scomponi(DESCRIZIONE)).thenThrow(new OscuramentoNonDisponibileException());
        when(servizio.rifiutaInvio(opt, RIFERIMENTO)).thenReturn(false);

        assertThatThrownBy(() -> invio.invia(opt, dati(DESCRIZIONE), RIFERIMENTO))
                .isExactlyInstanceOf(OscuramentoNonDisponibileException.class);
        verify(servizio, never()).registra(any(), any(), any(), any());
    }

    @Test
    @DisplayName("L'accesso si controlla prima di inviare il testo al riconoscimento")
    void accessoControllatoPrima() {
        var banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);

        assertThatThrownBy(() -> invio.invia(banco, dati(DESCRIZIONE), null))
                .isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(riconoscimento, servizio, privacy);
    }

    @Test
    @DisplayName("La forma dei dati si controlla prima di inviare il testo al riconoscimento")
    void formaControllataPrima() {
        assertThatThrownBy(() -> invio.invia(opt, dati("a".repeat(LUNGHEZZA_MASSIMA + 1)), null))
                .isInstanceOf(DatiRichiestaNonValidiException.class);
        verifyNoInteractions(riconoscimento, servizio, privacy);
    }

    @Test
    @DisplayName("Con l'oscuramento disattivato dal Banco registra la descrizione scritta, con la sua impronta")
    void oscuramentoDisattivato() {
        when(privacy.oscuramentoAttivo()).thenReturn(false);

        invio.invia(opt, dati("  " + DESCRIZIONE + "  "), RIFERIMENTO);

        verifyNoInteractions(riconoscimento);
        verify(servizio).registra(opt, new DatiInvio(1, TipoDestinatario.PERSONA, "napoli", DESCRIZIONE),
                new DescrizioneScritta(DESCRIZIONE, impronte.di(opt.accountId(), RIFERIMENTO, DESCRIZIONE), true),
                RIFERIMENTO);
        verifyNoMoreInteractions(servizio);
    }

    @Test
    @DisplayName("Oscuramento riattivato prima di inserire il testo in chiaro: oscura la descrizione e la registra")
    void riattivatoDuranteLInvio() {
        var impronta = impronte.di(opt.accountId(), RIFERIMENTO, DESCRIZIONE);
        var inChiaro = new DatiInvio(1, TipoDestinatario.PERSONA, "napoli", DESCRIZIONE);
        var oscurati = inChiaro.conDescrizione("La misura serve a [Persona 1] per il trasporto");
        var sintesi = new RichiestaSintesi(UUID.randomUUID(), Instant.EPOCH, 1, "M01", StatoRichiesta.CREATA, "Creata", false, 0);
        when(privacy.oscuramentoAttivo()).thenReturn(false);
        when(servizio.registra(opt, inChiaro, new DescrizioneScritta(DESCRIZIONE, impronta, true), RIFERIMENTO))
                .thenThrow(new OscuramentoRiattivatoException());
        when(riconoscimento.scomponi(DESCRIZIONE)).thenReturn(List.of(new Testo("La misura serve a "),
                new DatoPersonale(CategoriaDatoPersonale.PERSONA, "p1"), new Testo(" per il trasporto")));
        when(servizio.registra(opt, oscurati, new DescrizioneScritta(DESCRIZIONE, impronta, false), RIFERIMENTO))
                .thenReturn(sintesi);

        assertThat(invio.invia(opt, dati(DESCRIZIONE), RIFERIMENTO)).isEqualTo(sintesi);

        var ordine = inOrder(servizio, riconoscimento);
        ordine.verify(servizio).registra(opt, inChiaro, new DescrizioneScritta(DESCRIZIONE, impronta, true),
                RIFERIMENTO);
        ordine.verify(riconoscimento).scomponi(DESCRIZIONE);
        ordine.verify(servizio).registra(opt, oscurati, new DescrizioneScritta(DESCRIZIONE, impronta, false),
                RIFERIMENTO);
    }

    @Test
    @DisplayName("Oscuramento riattivato con il servizio giù: nessuna registrazione in chiaro e rifiuto certo")
    void riattivatoConIlServizioGiu() {
        when(privacy.oscuramentoAttivo()).thenReturn(false);
        when(servizio.registra(eq(opt), any(), any(), eq(RIFERIMENTO))).thenThrow(new OscuramentoRiattivatoException());
        when(riconoscimento.scomponi(DESCRIZIONE)).thenThrow(new OscuramentoNonDisponibileException());
        when(servizio.rifiutaInvio(opt, RIFERIMENTO)).thenReturn(true);

        assertThatThrownBy(() -> invio.invia(opt, dati(DESCRIZIONE), RIFERIMENTO))
                .isInstanceOf(RichiestaNonRegistrataException.class);
        verify(servizio).registra(eq(opt), any(), any(), eq(RIFERIMENTO));
        verify(servizio).rifiutaInvio(opt, RIFERIMENTO);
        verifyNoMoreInteractions(servizio);
    }

    @Test
    @DisplayName("Gli stessi dati danno la stessa impronta")
    void improntaStabile() {
        assertThat(impronte.di(OPT_ID, RIFERIMENTO, DESCRIZIONE))
                .isEqualTo(impronte.di(OPT_ID, RIFERIMENTO, DESCRIZIONE));
    }

    @ParameterizedTest(name = "cambia {0}")
    @MethodSource("improntaDiversa")
    @DisplayName("L'impronta distingue descrizione, riferimento, OPT e chiave")
    void improntaDistinta(String cosaCambia, ImprontaDescrizione diversa) {
        assertThat(diversa).isNotEqualTo(impronte.di(OPT_ID, RIFERIMENTO, DESCRIZIONE));
    }

    static Stream<Arguments> improntaDiversa() {
        var impronte = new ImpronteDescrizioni(CHIAVE);
        return Stream.of(
                Arguments.of("descrizione",
                        impronte.di(OPT_ID, RIFERIMENTO, "La misura serve a Anna Bianchi per il trasporto")),
                Arguments.of("riferimento", impronte.di(OPT_ID, UUID.randomUUID(), DESCRIZIONE)),
                Arguments.of("OPT", impronte.di(UUID.randomUUID(), RIFERIMENTO, DESCRIZIONE)),
                Arguments.of("chiave", new ImpronteDescrizioni("un'altra chiave lunga almeno 32 byte")
                        .di(OPT_ID, RIFERIMENTO, DESCRIZIONE)));
    }

    @Test
    @DisplayName("L'impronta manca senza riferimento o senza descrizione")
    void improntaAssente() {
        assertThat(impronte.di(OPT_ID, null, DESCRIZIONE)).as("senza riferimento").isNull();
        assertThat(impronte.di(OPT_ID, RIFERIMENTO, null)).as("senza descrizione").isNull();
    }

    @Test
    @DisplayName("Impronta e descrizione scritta non riportano il testo nel toString")
    void toStringSenzaTesto() {
        var impronta = impronte.di(OPT_ID, RIFERIMENTO, DESCRIZIONE);

        assertThat(impronta.toString()).doesNotContain("Mario");
        assertThat(new DescrizioneScritta(DESCRIZIONE, impronta, true).toString())
                .doesNotContain("Mario").contains("testo=presente", "daRicontrollare=true");
        assertThat(new DescrizioneScritta(null, null, false).toString()).contains("testo=assente");
    }

    @Test
    @DisplayName("Una chiave troppo corta ferma l'avvio")
    void chiaveCorta() {
        assertThatThrownBy(() -> new ImpronteDescrizioni("corta")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Senza chiave ogni avvio ne usa una casuale")
    void senzaChiave() {
        assertThat(new ImpronteDescrizioni(" ").di(OPT_ID, RIFERIMENTO, DESCRIZIONE))
                .isNotEqualTo(new ImpronteDescrizioni("").di(OPT_ID, RIFERIMENTO, DESCRIZIONE));
    }
}
