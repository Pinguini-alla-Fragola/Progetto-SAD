package it.unina.picus.comunicazioni.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.shared.Errori;

/** Limiti di oggetto e testo (#491): contano i caratteri Unicode, non le unità UTF-16. */
@Tag("unit")
@Tag("issue-491")
@DisplayName("Regola su oggetto e testo delle comunicazioni")
class RegolaContenutoTest {

    private static final String EMOJI = "📅";

    @Test
    @DisplayName("Un oggetto di 150 caratteri con un'emoji finale è accettato, come 150 lettere")
    void oggettoConEmoji() {
        assertThat(verifica("A".repeat(149) + EMOJI, "Testo").vuoto()).isTrue();
        assertThat(verifica("A".repeat(150), "Testo").vuoto()).isTrue();
    }

    @Test
    @DisplayName("Oltre i 150 caratteri l'oggetto è respinto, anche se l'ultimo è un'emoji")
    void oggettoTroppoLungo() {
        assertThat(verifica("A".repeat(150) + EMOJI, "Testo").perCampo())
                .containsEntry(CampoComunicazione.TITOLO, "L'oggetto può avere al massimo 150 caratteri");
    }

    @Test
    @DisplayName("Il testo segue la stessa regola sui 10.000 caratteri")
    void testoConEmoji() {
        assertThat(verifica(null, "A".repeat(9_999) + EMOJI).vuoto()).isTrue();
        assertThat(verifica(null, "A".repeat(10_000) + EMOJI).perCampo())
                .containsKey(CampoComunicazione.CONTENUTO);
    }

    private static Errori verifica(String titolo, String contenuto) {
        var bozza = new BozzaComunicazione(titolo, contenuto, TipoDestinatari.TUTTE_LE_OPT, Set.of(),
                LetturaGruppo.LEGGIBILE, List.of(), GenereComunicazione.COMUNICAZIONE);
        var errori = new Errori();
        new RegolaContenuto().verifica(bozza, errori);
        return errori;
    }
}
