package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;

/** CPLX-002: le regole di forma dell'invio si verificano senza servizio né catalogo. */
@Tag("unit")
@DisplayName("Validazione dei dati di invio")
class ValidazioneInvioTest {

    @Test
    @DisplayName("Dati assenti: errori su misura, destinatario e comune")
    void datiAssenti() {
        assertThatThrownBy(() -> ValidazioneInvio.normalizza(null))
                .isInstanceOfSatisfying(DatiRichiestaNonValidiException.class, e -> assertThat(e.campi())
                        .containsOnly(entry("misuraId", ValidazioneInvio.ERRORE_MISURA),
                                entry("tipoDestinatario", "Seleziona PERSONA o NUCLEO"),
                                entry("comuneCodice", ValidazioneInvio.ERRORE_COMUNE)));
    }

    @Test
    @DisplayName("Toglie gli spazi ai bordi e tratta una descrizione vuota come assente")
    void normalizza() {
        var dati = ValidazioneInvio.normalizza(new DatiInvio(1, TipoDestinatario.NUCLEO, "  napoli ", "   ", 3));

        assertThat(dati).isEqualTo(new DatiInvio(1, TipoDestinatario.NUCLEO, "napoli", null, 3));
    }

    @Test
    @DisplayName("A capo e tabulazione sono ammessi nella descrizione")
    void aCapoETabulazioneAmmessi() {
        var ammessa = ValidazioneInvio.normalizza(
                new DatiInvio(1, TipoDestinatario.PERSONA, "napoli", "riga\nriga\tcolonna"));

        assertThat(ammessa.description()).isEqualTo("riga\nriga\tcolonna");
    }

    @Test
    @DisplayName("Rifiuta gli altri caratteri di controllo nella descrizione")
    void caratteriDiControllo() {
        assertThatThrownBy(() -> ValidazioneInvio.normalizza(
                new DatiInvio(1, TipoDestinatario.PERSONA, "napoli", "campanello\u0007")))
                .isInstanceOfSatisfying(DatiRichiestaNonValidiException.class,
                        e -> assertThat(e.campi()).containsOnlyKeys("description"));
    }
}
