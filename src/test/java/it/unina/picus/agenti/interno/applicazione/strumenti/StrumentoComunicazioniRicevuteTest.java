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
import org.junit.jupiter.api.Tag;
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

@DisplayName("Assistenti AI: comunicazioni ricevute, in elenco e nel dettaglio")
@Tag("unit")
@Tag("task-607")
class StrumentoComunicazioniRicevuteTest {

    private static final IdentitaAutenticata OPERATORE = new IdentitaAutenticata(UUID.randomUUID(),
            RuoloUtente.OPERATORE);
    private static final ChiamataAssistente CHIAMATA = new ChiamataAssistente(OPERATORE, "c1",
            "https://assistente.example/client.json", Set.of(Ambito.LETTURA), "203.0.113.7");

    private final LettureComunicazioniApi letture = mock(LettureComunicazioniApi.class);
    private final StrumentoComunicazioniRicevute strumento = new StrumentoComunicazioniRicevute(letture,
            new Riferimenti(null, null, new Pseudonimi("x".repeat(32)), "https://picus.example/"));

    @Test
    @DisplayName("Titolo e testo liberi restano in PICUS anche nella lettura di un solo messaggio")
    void soloMetadati() {
        SintesiComunicazione comunicazione = new SintesiComunicazione(UUID.randomUUID(), "TitoloCanarino",
                "TestoCanarino", false,
                Instant.parse("2026-12-01T09:00:00Z"), 1, 2, null, null);
        when(letture.ricevute(eq(OPERATORE), eq(false), any())).thenReturn(Pagina.di(List.of(comunicazione),
                new Paginazione(0, 20), 1));
        when(letture.consulta(OPERATORE, comunicazione.id())).thenReturn(comunicazione);

        Elenco<?> elenco = (Elenco<?>) strumento.esegui(CHIAMATA, new ArgomentiStrumento(Map.of()));
        var voce = (StrumentoComunicazioniRicevute.VoceRicevuta) elenco.elementi().getFirst();
        var intera = (StrumentoComunicazioniRicevute.VoceRicevuta) strumento.esegui(CHIAMATA,
                new ArgomentiStrumento(Map.of("comunicazione", comunicazione.id().toString())));

        assertThat(intera).isEqualTo(voce);
        assertThat(voce.toString()).doesNotContain("TitoloCanarino", "TestoCanarino");
        assertThat(voce.pagina()).isEqualTo("https://picus.example/comunicazioni/" + comunicazione.id());
        assertThat(voce.confermata()).isFalse();
    }
}
