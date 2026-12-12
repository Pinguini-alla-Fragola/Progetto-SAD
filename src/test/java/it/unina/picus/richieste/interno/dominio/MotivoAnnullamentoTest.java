package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;

@Tag("unit")
@DisplayName("Motivo dell'annullamento scritto o oscurato")
class MotivoAnnullamentoTest {

    private final List<String> oscurati = new ArrayList<>();
    private final UnaryOperator<String> persona = testo -> {
        oscurati.add(testo);
        return testo.replace("Mario Rossi", "[Persona 1]");
    };

    @Test
    @DisplayName("Oscurato: si registra il testo con i segnaposto, anche con un telefono già sostituito")
    void registraIlTestoOscurato() {
        var motivo = MotivoAnnullamento.oscurato("Mario Rossi ha rinunciato",
                testo -> "[Persona 1] ha rinunciato, tel. [Telefono 1]");

        assertThat(motivo.vuoto()).isFalse();
        assertThat(motivo.daRegistrare()).isEqualTo("[Persona 1] ha rinunciato, tel. [Telefono 1]");
    }

    @Test
    @DisplayName("Oscurato: i segnaposto possono superare i 500 caratteri del testo scritto")
    void segnapostoOltreIlLimite() {
        String scritto = "x".repeat(495) + "Al Bo";

        var motivo = MotivoAnnullamento.oscurato(scritto, testo -> testo.replace("Al Bo", "[Persona 1]"));

        assertThat(scritto).hasSize(500);
        assertThat(motivo.daRegistrare()).hasSizeGreaterThan(500).endsWith("[Persona 1]");
    }

    @ParameterizedTest(name = "forma non valida n. {index}")
    @ValueSource(strings = {"Motivo \u0007 con un controllo", "Motivo \uD800"})
    @DisplayName("Oscurato: una forma non valida è rifiutata prima dell'oscuramento")
    void formaNonValidaPrimaDellOscuramento(String scritto) {
        assertThatExceptionOfType(DatiRichiestaNonValidiException.class)
                .isThrownBy(() -> MotivoAnnullamento.oscurato(scritto, persona))
                .satisfies(errore -> assertThat(errore.campi()).containsOnlyKeys("motivo"));
        assertThat(oscurati).isEmpty();
    }

    @Test
    @DisplayName("Oscurato: oltre 500 caratteri il testo scritto è rifiutato prima dell'oscuramento")
    void troppoLungoPrimaDellOscuramento() {
        assertThatExceptionOfType(DatiRichiestaNonValidiException.class)
                .isThrownBy(() -> MotivoAnnullamento.oscurato("x".repeat(501), persona))
                .satisfies(errore -> assertThat(errore.campi())
                        .containsEntry("motivo", "Il motivo può contenere al massimo 500 caratteri"));
        assertThat(oscurati).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "  "})
    @DisplayName("Oscurato: un motivo vuoto non passa dall'oscuramento e si registra vuoto")
    void vuotoSenzaOscuramento(String scritto) {
        var motivo = MotivoAnnullamento.oscurato(scritto, persona);

        assertThat(motivo.vuoto()).isTrue();
        assertThat(motivo.daRegistrare()).isNull();
        assertThat(oscurati).isEmpty();
    }

    @Test
    @DisplayName("Scritto: identificativi rifiutati alla registrazione, come prima dell'oscuramento")
    void scrittoConIdentificativi() {
        var motivo = MotivoAnnullamento.scritto("Chiamare il 333 123 4567");

        assertThatExceptionOfType(DatiRichiestaNonValidiException.class)
                .isThrownBy(motivo::daRegistrare)
                .satisfies(errore -> assertThat(errore.campi()).extractingByKey("motivo").asString()
                        .startsWith("Togli email, telefoni, codici fiscali e IBAN"));
    }

    @Test
    @DisplayName("Un motivo obbligatorio oscurato annulla la pratica con i segnaposto")
    void annullaConIlMotivoOscurato() {
        var pratica = new RichiestaDiMisura(UUID.randomUUID(), UUID.randomUUID(), 1L, TipoDestinatario.PERSONA,
                "napoli", null, Instant.EPOCH, StatoRichiesta.PRESA_IN_CARICO, null, null, null, null);

        var annullata = pratica.annulla(MotivoAnnullamento.oscurato("Rinuncia di Mario Rossi", persona));

        assertThat(annullata.motivoAnnullamento()).isEqualTo("Rinuncia di [Persona 1]");
    }

    @Test
    @DisplayName("toString non riporta il testo")
    void toStringSenzaTesto() {
        assertThat(MotivoAnnullamento.scritto("Mario Rossi").toString()).isEqualTo("MotivoAnnullamento[scritto]");
        assertThat(MotivoAnnullamento.oscurato("Mario Rossi", persona).toString())
                .isEqualTo("MotivoAnnullamento[oscurato]");
        assertThat(MotivoAnnullamento.scritto(null).toString()).isEqualTo("MotivoAnnullamento[assente]");
    }
}
