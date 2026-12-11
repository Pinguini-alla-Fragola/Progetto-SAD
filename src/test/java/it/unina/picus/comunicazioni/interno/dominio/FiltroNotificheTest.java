package it.unina.picus.comunicazioni.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.CategoriaNotifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;

/**
 * Test di unità della #385 sui criteri di ricerca del centro notifiche (story #382, criterio 3).
 *
 * Classi di equivalenza sul filtro scelto: nessuna categoria (tutte le notifiche) oppure una delle quattro, ciascuna
 * con e senza «Solo non lette». Lo stato di lettura non cambia i tipi cercati.
 */
@Tag("task-385")
@Tag("unit")
@DisplayName("#385 Criteri di ricerca delle notifiche")
class FiltroNotificheTest {

    @Test
    @DisplayName("Senza filtri si cercano tutte le notifiche, lette e non lette")
    void tutte() {
        assertThat(FiltroNotifiche.TUTTE.categoria()).isNull();
        assertThat(FiltroNotifiche.TUTTE.soloNonLette()).isFalse();
        assertThat(FiltroNotifiche.TUTTE.tipi()).isEqualTo(TipoAvviso.notificabili());
    }

    @Test
    @DisplayName("Senza categoria i tipi cercati sono tutti i notificabili, mai la risposta tardiva")
    void senzaCategoria() {
        FiltroNotifiche soloNonLette = new FiltroNotifiche(null, true);

        assertThat(soloNonLette.tipi()).isEqualTo(TipoAvviso.notificabili())
            .doesNotContain(TipoAvviso.RISPOSTA_TARDIVA);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(CategoriaNotifica.class)
    @DisplayName("Con una categoria si cercano solo i suoi tipi, con o senza «Solo non lette»")
    void conCategoria(CategoriaNotifica categoria) {
        FiltroNotifiche tutte = new FiltroNotifiche(categoria, false);
        FiltroNotifiche nonLette = new FiltroNotifiche(categoria, true);

        assertThat(tutte.tipi()).isEqualTo(categoria.tipi());
        assertThat(nonLette.tipi()).isEqualTo(categoria.tipi());
        assertThat(tutte.tipi()).isSubsetOf(TipoAvviso.notificabili());
    }

    @Test
    @DisplayName("Due filtri con gli stessi criteri sono uguali; cambia lo stato di lettura e non lo sono più")
    void uguaglianza() {
        assertThat(new FiltroNotifiche(null, false)).isEqualTo(FiltroNotifiche.TUTTE);
        assertThat(new FiltroNotifiche(CategoriaNotifica.MONITORAGGIO, true))
            .isEqualTo(new FiltroNotifiche(CategoriaNotifica.MONITORAGGIO, true))
            .isNotEqualTo(new FiltroNotifiche(CategoriaNotifica.MONITORAGGIO, false));
    }
}
