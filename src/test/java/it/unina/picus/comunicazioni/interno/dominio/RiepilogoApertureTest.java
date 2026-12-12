package it.unina.picus.comunicazioni.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.OptionalInt;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture.ConteggiAperture;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture.Stato;

/** Stato del riepilogo mensile (#262): i conteggi escono solo a mese chiuso da 168 ore e con almeno 10 account. */
@Tag("issue-322")
@Tag("unit")
@DisplayName("Riepilogo mensile delle aperture")
class RiepilogoApertureTest {

    private static final GruppoAperture NOVEMBRE =
            new GruppoAperture(LocalDate.of(2026, 11, 1), GenereComunicazione.PROMEMORIA);
    private static final Instant DEFINITIVO = Instant.parse("2026-12-07T23:00:00Z");

    @Test
    @DisplayName("Prima della chiusura più 168 ore il gruppo è in corso e non mostra numeri, anche se sufficiente")
    void inCorso() {
        RiepilogoAperture riepilogo = RiepilogoAperture.di(new ConteggiAperture(NOVEMBRE, 40, 12, true),
                DEFINITIVO.minus(Duration.ofNanos(1)));

        assertThat(riepilogo.stato()).isEqualTo(Stato.IN_CORSO);
        assertThat(riepilogo.definitivoDal()).isEqualTo(DEFINITIVO);
        assertThat(riepilogo.invii()).isEmpty();
        assertThat(riepilogo.aperture()).isEmpty();
    }

    @Test
    @DisplayName("Dal momento esatto in cui è definitivo, con 10 account distinti mostra invii e aperture, anche zero")
    void definitivo() {
        RiepilogoAperture riepilogo = RiepilogoAperture.di(new ConteggiAperture(NOVEMBRE, 10, 0, true), DEFINITIVO);

        assertThat(riepilogo.stato()).isEqualTo(Stato.DEFINITIVO);
        assertThat(riepilogo.invii()).hasValue(10);
        assertThat(riepilogo.aperture()).hasValue(0);
    }

    @Test
    @DisplayName("Sotto 10 account distinti il gruppo dice solo «Dati insufficienti», senza conteggi")
    void datiInsufficienti() {
        RiepilogoAperture riepilogo = RiepilogoAperture.di(new ConteggiAperture(NOVEMBRE, 25, 7, false),
                DEFINITIVO.plus(Duration.ofDays(30)));

        assertThat(riepilogo.stato()).isEqualTo(Stato.DATI_INSUFFICIENTI);
        assertThat(riepilogo.invii()).isEmpty();
        assertThat(riepilogo.aperture()).isEmpty();
    }

    @Test
    @DisplayName("Un riepilogo non definitivo non può portare conteggi")
    void conteggiSoloNelDefinitivo() {
        assertThatThrownBy(() -> new RiepilogoAperture(NOVEMBRE.mese(), NOVEMBRE.genere(), Stato.DATI_INSUFFICIENTI,
                DEFINITIVO, OptionalInt.of(3), OptionalInt.of(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RiepilogoAperture(NOVEMBRE.mese(), NOVEMBRE.genere(), Stato.DEFINITIVO,
                DEFINITIVO, OptionalInt.empty(), OptionalInt.empty())).isInstanceOf(IllegalArgumentException.class);
    }
}
