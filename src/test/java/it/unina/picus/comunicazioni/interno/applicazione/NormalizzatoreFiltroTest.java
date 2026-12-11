package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.FiltroComunicazioni.FiltroAllegati;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.ParametriElencoNonValidiException;

/**
 * Ricerca degli elenchi delle comunicazioni con le regole comuni degli elenchi: genere con lo stesso enum delle
 * comunicazioni salvate, pagina e dimensione come negli altri elenchi, errori sul parametro.
 */
@Tag("unit")
@DisplayName("Ricerca negli elenchi delle comunicazioni")
class NormalizzatoreFiltroTest {

    @ParameterizedTest(name = "Lo slug «{0}» della pagina diventa il genere salvato {1}")
    @CsvSource({"promemoria, PROMEMORIA", "comunicazioni, COMUNICAZIONE"})
    void slugDelGenere(String slug, GenereComunicazione genere) {
        assertThat(NormalizzatoreFiltro.normalizza(genere(slug)).filtro().genere()).isEqualTo(genere);
    }

    @Test
    @DisplayName("Senza filtri non si filtra e si legge la prima pagina da 20")
    void nessunFiltro() {
        NormalizzatoreFiltro.ElencoRichiesto vuoto = NormalizzatoreFiltro.normalizza(null);
        assertThat(vuoto.filtro().genere()).isNull();
        assertThat(vuoto.filtro().destinatari()).isNull();
        assertThat(vuoto.filtro().allegati()).isEqualTo(FiltroAllegati.QUALSIASI);
        assertThat(vuoto.filtro().testo()).isEmpty();
        assertThat(vuoto.paginazione()).isEqualTo(Paginazione.PRIMA);
        assertThat(NormalizzatoreFiltro.normalizza(genere(" ")).filtro().genere()).isNull();
    }

    @Test
    @DisplayName("Un genere sconosciuto è segnalato sul suo parametro, come negli altri elenchi")
    void genereSconosciuto() {
        assertThatThrownBy(() -> NormalizzatoreFiltro.normalizza(genere("promemorie")))
                .isInstanceOfSatisfying(ParametriElencoNonValidiException.class,
                        ex -> assertThat(ex.campi()).containsOnlyKeys("genere"));
    }

    @Test
    @DisplayName("Pagina e dimensione sono quelle degli altri elenchi")
    void paginazione() {
        assertThat(NormalizzatoreFiltro.normalizza(
                new RichiestaElenco(null, null, null, null, null, "3", "50")).paginazione())
                .isEqualTo(new Paginazione(3, 50));
        assertThatThrownBy(() -> NormalizzatoreFiltro.normalizza(
                new RichiestaElenco(null, null, null, null, null, "x", "500")))
                .isInstanceOfSatisfying(ParametriElencoNonValidiException.class,
                        ex -> assertThat(ex.campi()).containsOnlyKeys("pagina", "dimensione"));
    }

    @Test
    @DisplayName("Il tipo di destinatari si riconosce per nome")
    void destinatari() {
        assertThat(NormalizzatoreFiltro.normalizza(new RichiestaElenco(null, TipoDestinatari.values()[0].name(), null,
                null, null, null, null)).filtro().destinatari()).isEqualTo(TipoDestinatari.values()[0]);
        assertThatThrownBy(() -> NormalizzatoreFiltro.normalizza(
                new RichiestaElenco(null, "NESSUNO", null, null, null, null, null)))
                .isInstanceOfSatisfying(ParametriElencoNonValidiException.class,
                        ex -> assertThat(ex.campi()).containsOnlyKeys("destinatari"));
    }

    @Test
    @DisplayName("Il testo da cercare conta i caratteri Unicode: 100 emoji entrano, 101 no")
    void testoInCaratteri() {
        String cento = "😀".repeat(100);
        assertThat(NormalizzatoreFiltro.normalizza(testo(cento)).filtro().testo()).isEqualTo(cento);
        assertThatThrownBy(() -> NormalizzatoreFiltro.normalizza(testo(cento + "😀")))
                .isInstanceOfSatisfying(ParametriElencoNonValidiException.class,
                        ex -> assertThat(ex.campi()).containsOnlyKeys("testo"));
    }

    private static RichiestaElenco genere(String genere) {
        return new RichiestaElenco(null, null, null, null, genere, null, null);
    }

    private static RichiestaElenco testo(String testo) {
        return new RichiestaElenco(testo, null, null, null, null, null, null);
    }
}
