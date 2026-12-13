package it.unina.picus.agenti.interno.applicazione.strumenti;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.comunicazioni.api.LettureComunicazioniApi;
import it.unina.picus.comunicazioni.api.LettureComunicazioniApi.SintesiComunicazione;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

@DisplayName("Assistenti AI: comunicazioni ricevute, in elenco e per intero")
class StrumentoComunicazioniRicevuteTest {

    private static final IdentitaAutenticata OPERATORE = new IdentitaAutenticata(UUID.randomUUID(),
            RuoloUtente.OPERATORE);
    private static final ChiamataAssistente CHIAMATA = new ChiamataAssistente(OPERATORE, "c1",
            "https://assistente.example/client.json", Set.of(Ambito.LETTURA), "203.0.113.7");

    private final LettureComunicazioniApi letture = mock(LettureComunicazioniApi.class);
    private final StrumentoComunicazioniRicevute strumento = new StrumentoComunicazioniRicevute(letture,
            new Riferimenti(null, null, new Pseudonimi("chiave"), "https://picus.example/"));

    @Test
    @DisplayName("In elenco il testo lungo si taglia senza spezzare un'emoji; per intero arriva fino al limite")
    void testoTagliato() {
        String lungo = "a".repeat(StrumentoComunicazioniRicevute.TESTO_IN_ELENCO - 1) + "😀" + "b".repeat(50);
        SintesiComunicazione comunicazione = new SintesiComunicazione(UUID.randomUUID(), "Avviso", lungo, false,
                Instant.parse("2026-12-01T09:00:00Z"), 1, 2, null, null);
        when(letture.ricevute(eq(OPERATORE), eq(false), any())).thenReturn(Pagina.di(List.of(comunicazione),
                new Paginazione(0, 20), 1));
        when(letture.consulta(OPERATORE, comunicazione.id())).thenReturn(comunicazione);

        Elenco<?> elenco = (Elenco<?>) strumento.esegui(CHIAMATA, new ArgomentiStrumento(Map.of()));
        var voce = (StrumentoComunicazioniRicevute.VoceRicevuta) elenco.elementi().getFirst();
        var intera = (StrumentoComunicazioniRicevute.VoceRicevuta) strumento.esegui(CHIAMATA,
                new ArgomentiStrumento(Map.of("comunicazione", comunicazione.id().toString())));

        assertThat(voce.testoTroncato()).isTrue();
        assertThat(voce.testo()).isEqualTo("a".repeat(StrumentoComunicazioniRicevute.TESTO_IN_ELENCO - 1) + "…");
        assertThat(voce.pagina()).isEqualTo("https://picus.example/comunicazioni/" + comunicazione.id());
        assertThat(voce.confermata()).isFalse();
        assertThat(intera.testoTroncato()).isFalse();
        assertThat(intera.testo()).isEqualTo(lungo);
    }
}
