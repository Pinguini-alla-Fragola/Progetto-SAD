package it.unina.picus.richieste.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import it.unina.picus.richieste.interno.dominio.DescrizioneOscurata;

/**
 * #257: contratto con il servizio RizzoPII vero, avviato a parte. Gira solo con {@code PICUS_OSCURAMENTO_PROVA_URL},
 * per esempio {@code http://127.0.0.1:5005} dopo {@code docker compose --profile oscuramento up picus-oscuramento} con
 * la porta pubblicata in locale.
 */
@Tag("unit")
@EnabledIfEnvironmentVariable(named = "PICUS_OSCURAMENTO_PROVA_URL", matches = "https?://.+")
@DisplayName("Contratto con il servizio RizzoPII")
class RiconoscimentoRizzoPiiContrattoTest {

    private final RiconoscimentoRizzoPii client = new RiconoscimentoRizzoPii(
            URI.create(System.getenv("PICUS_OSCURAMENTO_PROVA_URL")), Duration.ofSeconds(30));

    private String oscura(String descrizione) {
        return DescrizioneOscurata.componi(client.scomponi(descrizione));
    }

    @Test
    @DisplayName("Criterio della storia")
    void esempioDellaStoria() {
        assertThat(oscura("La misura serve a Mario Rossi per il trasporto"))
                .isEqualTo("La misura serve a [Persona 1] per il trasporto");
    }

    @Test
    @DisplayName("Identificativi sostituiti, contesto in chiaro")
    void identificativiEContesto() {
        String oscurata = oscura("Mario Rossi, 45 anni, abita in via Roma 12 a Napoli (CF RSSMRA85H12F205Y), "
                + "tel. 333 1234567, IBAN IT60X0542811101000000123456, email mario.rossi@example.it.");

        assertThat(oscurata)
                .doesNotContain("Mario", "Rossi", "via Roma", "RSSMRA85H12F205Y", "333 1234567",
                        "IT60X0542811101000000123456", "mario.rossi@example.it")
                .contains("[Persona 1]", "45 anni", "Napoli", "[Codice fiscale 1]", "[Telefono 1]", "[IBAN 1]",
                        "[Email 1]");
    }

    @Test
    @DisplayName("Stessa persona, stesso segnaposto")
    void stessaPersona() {
        assertThat(oscura("Mario Rossi chiede il trasporto; Mario Rossi non guida."))
                .isEqualTo("[Persona 1] chiede il trasporto; [Persona 1] non guida.");
    }

    @Test
    @DisplayName("A capo, tabulazioni, emoji e spazi non separabili ai bordi restano dove sono")
    void caratteriParticolari() {
        assertThat(oscura(" Prima riga\r\n\tSeconda riga 😊 per Mario Rossi. "))
                .isEqualTo(" Prima riga\r\n\tSeconda riga 😊 per [Persona 1]. ");
    }

    @Test
    @DisplayName("Senza dati personali il testo torna invariato")
    void invariata() {
        String descrizione = "Accompagnamento ai servizi del territorio entro il 12/03/2027, 150 euro.";

        assertThat(oscura(descrizione)).isEqualTo(descrizione);
    }
}
