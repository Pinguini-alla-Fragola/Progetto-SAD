package it.unina.picus.comunicazioni.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.shared.Errori;

/** Limiti di oggetto e testo (#491): contano i caratteri Unicode, non le unità UTF-16. */
@Tag("issue-491")
@Tag("unit")
@DisplayName("Regola su oggetto e testo delle comunicazioni")
class RegolaContenutoTest {

    private static final String EMOJI = "📅";
    private static final int MASSIMO_OGGETTO = 150;
    private static final int MASSIMO_TESTO = 10_000;

    static Stream<Arguments> alLimite() {
        return Stream.of(
                Arguments.of("oggetto di 150 caratteri con un'emoji finale", "A".repeat(MASSIMO_OGGETTO - 1) + EMOJI,
                        "Testo"),
                Arguments.of("oggetto di 150 lettere", "A".repeat(MASSIMO_OGGETTO), "Testo"),
                Arguments.of("testo di 10.000 caratteri con un'emoji finale", null,
                        "A".repeat(MASSIMO_TESTO - 1) + EMOJI));
    }

    @ParameterizedTest(name = "Al limite è accettato: {0}")
    @MethodSource("alLimite")
    void alLimiteAccettato(String caso, String titolo, String contenuto) {
        assertThat(verifica(titolo, contenuto).perCampo()).isEmpty();
    }

    @Test
    @DisplayName("Oltre i 150 caratteri l'oggetto è respinto, anche se l'ultimo è un'emoji")
    void oggettoTroppoLungo() {
        assertThat(verifica("A".repeat(MASSIMO_OGGETTO) + EMOJI, "Testo").perCampo())
                .containsEntry(CampoComunicazione.TITOLO, "L'oggetto può avere al massimo 150 caratteri");
    }

    @Test
    @DisplayName("Oltre i 10.000 caratteri il testo è respinto, anche se l'ultimo è un'emoji")
    void testoTroppoLungo() {
        assertThat(verifica(null, "A".repeat(MASSIMO_TESTO) + EMOJI).perCampo())
                .containsKey(CampoComunicazione.CONTENUTO);
    }

    @Test
    @DisplayName("Una comunicazione che formattata non mostra niente da leggere è respinta sul testo")
    void comunicazioneSenzaNienteDaLeggere() {
        assertThat(verifica(null, "---\n\n&nbsp;").perCampo()).containsEntry(CampoComunicazione.CONTENUTO,
                "Una volta formattato il testo non mostra niente da leggere: scrivi qualcosa oltre ai segni della"
                        + " formattazione");
        assertThat(verifica(null, "[Turno]: 15:00").perCampo()).isEmpty();
    }

    @Test
    @DisplayName("Un promemoria è testo semplice: i segni si leggono come sono scritti e non vengono controllati")
    void promemoriaInTestoSemplice() {
        assertThat(verifica(null, "---", GenereComunicazione.PROMEMORIA).perCampo()).isEmpty();
    }

    private static Errori verifica(String titolo, String contenuto) {
        return verifica(titolo, contenuto, GenereComunicazione.COMUNICAZIONE);
    }

    private static Errori verifica(String titolo, String contenuto, GenereComunicazione genere) {
        var bozza = new BozzaComunicazione(titolo, contenuto, TipoDestinatari.TUTTE_LE_OPT, Set.of(),
                LetturaGruppo.LEGGIBILE, List.of(), genere);
        var errori = new Errori();
        new RegolaContenuto().verifica(bozza, errori);
        return errori;
    }
}
