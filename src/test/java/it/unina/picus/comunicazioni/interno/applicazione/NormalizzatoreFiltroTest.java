package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;

/** Il filtro sul genere usa lo stesso enum delle comunicazioni salvate; senza scelta non filtra. */
@Tag("unit")
@DisplayName("Filtro sul genere delle comunicazioni")
class NormalizzatoreFiltroTest {

    @ParameterizedTest(name = "Lo slug «{0}» della pagina diventa il genere salvato {1}")
    @CsvSource({"promemoria, PROMEMORIA", "comunicazioni, COMUNICAZIONE"})
    void slugDelGenere(String slug, GenereComunicazione genere) {
        assertThat(NormalizzatoreFiltro.normalizza(richiesta(slug)).genere()).isEqualTo(genere);
    }

    @Test
    @DisplayName("Senza genere scelto non si filtra")
    void nessunFiltro() {
        assertThat(NormalizzatoreFiltro.normalizza(richiesta(" ")).genere()).isNull();
        assertThat(NormalizzatoreFiltro.normalizza(null).genere()).isNull();
    }

    @Test
    @DisplayName("Un genere sconosciuto è segnalato sul suo campo")
    void genereSconosciuto() {
        assertThatThrownBy(() -> NormalizzatoreFiltro.normalizza(richiesta("PROMEMORIA")))
                .isInstanceOfSatisfying(DatiComunicazioneNonValidiException.class,
                        ex -> assertThat(ex.campi()).containsOnlyKeys("genere"));
    }

    private static RichiestaElenco richiesta(String genere) {
        return new RichiestaElenco(null, null, null, null, genere, null);
    }
}
