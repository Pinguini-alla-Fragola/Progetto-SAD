package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.richieste.api.ConsultazioneContattiApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.web.StoricoContattiController.VoceContatto;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;

@Tag("unit")
@DisplayName("Storico dei contatti per il Banco")
class StoricoContattiControllerTest {
    private static final Instant INVIO = Instant.parse("2026-11-02T09:00:00Z");
    private static final UUID RICHIESTA = UUID.randomUUID();
    private static final UUID NOTO = UUID.randomUUID();
    private static final UUID SCONOSCIUTO = UUID.randomUUID();

    private final ConsultazioneRichiesteApi richieste = mock(ConsultazioneRichiesteApi.class);
    private final ConsultazioneContattiApi contatti = mock(ConsultazioneContattiApi.class);
    private final NomiAccountApi utenze = mock(NomiAccountApi.class);
    private final StoricoContattiController controller = new StoricoContattiController(richieste, contatti, utenze);

    @Test
    void ogniContattoHaIlNomeDellErogatoreAlPostoDellIdentificativo() {
        var banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
        var sintesi = new RichiestaSintesi(RICHIESTA, INVIO, 1L, "Accoglienza e ascolto",
                StatoRichiesta.PRESA_IN_CARICO, "Presa in carico", false, 1);
        when(richieste.consultaRichiesta(banco, RICHIESTA)).thenReturn(new RichiestaDettaglio(sintesi,
                UUID.randomUUID(), TipoDestinatario.PERSONA, "napoli", null, null, null, null, null, null, null));
        when(contatti.elencoContatti(banco, RICHIESTA)).thenReturn(List.of(
                contatto(NOTO, EsitoContatto.NON_DISPONIBILE), contatto(SCONOSCIUTO, EsitoContatto.IN_ATTESA)));
        when(utenze.nomiVisualizzati(Set.of(NOTO, SCONOSCIUTO))).thenReturn(Map.of(NOTO, "Sportello di prova"));

        var storico = controller.storico(banco, RICHIESTA);

        assertThat(storico.nomeMisura()).isEqualTo("Accoglienza e ascolto");
        assertThat(storico.contatti()).containsExactly(
                new VoceContatto("Sportello di prova", AmbitoContatto.STESSO_COMUNE, EsitoContatto.NON_DISPONIBILE, INVIO),
                new VoceContatto("Erogatore", AmbitoContatto.STESSO_COMUNE, EsitoContatto.IN_ATTESA, INVIO));
    }

    @Test
    void soloIlBancoLoLegge() {
        var opt = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);

        assertThatExceptionOfType(AccessoNegatoException.class).isThrownBy(() -> controller.storico(opt, RICHIESTA));
        verifyNoInteractions(richieste, contatti, utenze);
    }

    private static ContattoDisponibilita contatto(UUID erogatore, EsitoContatto esito) {
        return new ContattoDisponibilita(UUID.randomUUID(), RICHIESTA, erogatore, AmbitoContatto.STESSO_COMUNE, esito,
                INVIO);
    }
}
