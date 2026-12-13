package it.unina.picus.comunicazioni.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.OptionalInt;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture.ConteggiAperture;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture.Stato;

/**
 * Stato del riepilogo mensile (#262): i numeri escono subito, anche a mese in corso, solo se almeno una campagna del
 * gruppo ha 10 email misurate.
 */
@Tag("issue-322")
@Tag("unit")
@DisplayName("Riepilogo mensile delle aperture")
class RiepilogoApertureTest {

    private static final GruppoAperture NOVEMBRE =
            new GruppoAperture(LocalDate.of(2026, 11, 1), GenereComunicazione.PROMEMORIA);

    @Test
    @DisplayName("Con una campagna sopra la soglia mostra subito email e aperture, anche zero o più delle email")
    void disponibile() {
        RiepilogoAperture vuoto = RiepilogoAperture.di(new ConteggiAperture(NOVEMBRE, 10, 0, true));
        RiepilogoAperture ripetute = RiepilogoAperture.di(new ConteggiAperture(NOVEMBRE, 12, 30, true));

        assertThat(vuoto.stato()).isEqualTo(Stato.DISPONIBILE);
        assertThat(vuoto.invii()).hasValue(10);
        assertThat(vuoto.aperture()).hasValue(0);
        assertThat(ripetute.aperture()).as("aperture ripetute della stessa email").hasValue(30);
        assertThat(ripetute.mese()).isEqualTo(NOVEMBRE.mese());
        assertThat(ripetute.genere()).isEqualTo(NOVEMBRE.genere());
    }

    @Test
    @DisplayName("Senza campagne sopra la soglia il gruppo dice solo «Dati insufficienti», senza numeri")
    void datiInsufficienti() {
        RiepilogoAperture riepilogo = RiepilogoAperture.di(new ConteggiAperture(NOVEMBRE, 0, 0, false));

        assertThat(riepilogo.stato()).isEqualTo(Stato.DATI_INSUFFICIENTI);
        assertThat(riepilogo.invii()).isEmpty();
        assertThat(riepilogo.aperture()).isEmpty();
    }

    @Test
    @DisplayName("Un riepilogo non disponibile non può portare numeri, e uno disponibile li porta entrambi")
    void numeriSoloNelDisponibile() {
        assertThatThrownBy(() -> new RiepilogoAperture(NOVEMBRE.mese(), NOVEMBRE.genere(), Stato.DATI_INSUFFICIENTI,
                OptionalInt.of(3), OptionalInt.of(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RiepilogoAperture(NOVEMBRE.mese(), NOVEMBRE.genere(), Stato.DISPONIBILE,
                OptionalInt.of(10), OptionalInt.empty())).isInstanceOf(IllegalArgumentException.class);
    }
}
