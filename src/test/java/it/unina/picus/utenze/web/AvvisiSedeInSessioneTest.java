package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.util.SerializationUtils;

import it.unina.picus.utenze.interno.applicazione.AvvisiSedeOpt;

/** Gli avvisi appartengono solo al controllo corrente, anche dopo il ripristino della sessione. */
@Tag("unit")
class AvvisiSedeInSessioneTest {

    private final MockHttpSession sessione = new MockHttpSession();
    private final AvvisiSedeOpt avvisi = new AvvisiSedeOpt(UUID.randomUUID(), "file", Map.of(2L, "sede"));

    @Test
    void dopoLaSerializzazioneGliAvvisiSiConsumanoUnaSolaVolta() {
        UUID controllo = UUID.randomUUID();
        AvvisiSedeInSessione.inizia(sessione, controllo).completa(sessione, avvisi);
        var ripristinata = new MockHttpSession();
        ripristinata.deserializeState(SerializationUtils.clone(sessione.serializeState()));

        assertThat(AvvisiSedeInSessione.preleva(ripristinata, controllo)).isEqualTo(avvisi);
        assertThat(AvvisiSedeInSessione.preleva(ripristinata, controllo)).isNull();
    }

    @Test
    void unControlloTardivoNonRipristinaGliAvvisiDelFilePrecedenteSenzaIntestazione() {
        var primo = AvvisiSedeInSessione.inizia(sessione, null);
        var ultimo = AvvisiSedeInSessione.inizia(sessione, null);
        var senzaRimozioni = new AvvisiSedeOpt(avvisi.banco(), "altro file", Map.of());
        ultimo.completa(sessione, senzaRimozioni);
        primo.completa(sessione, avvisi);

        assertThat(AvvisiSedeInSessione.preleva(sessione, null)).isEqualTo(senzaRimozioni);
    }
}
