package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.NuovaProposta;

/** Campi di una proposta (#399): modalità dell'assegnazione, data futura, luogo in presenza, preferenze senza dati personali. */
@Tag("unit")
@Tag("issue-401")
@DisplayName("Validazione della proposta di appuntamento")
class ValidazionePropostaTest {

    private static final Instant ORA = Instant.parse("2030-03-01T08:00:00Z");
    private static final Instant DATA = Instant.parse("2030-03-14T09:30:00.123456789Z");

    private static NuovaProposta inPresenza(String luogo, String preferenze) {
        return new NuovaProposta(null, Modalita.IN_PRESENZA, DATA, luogo, preferenze);
    }

    private static Map<String, String> errori(NuovaProposta proposta, Modalita ammessa) {
        DatiRichiestaNonValidiException errore = (DatiRichiestaNonValidiException) catchThrowable(
                () -> ValidazioneProposta.valida(proposta, ammessa, ORA));
        assertThat(errore).as("la proposta va respinta").isNotNull();
        return errore.campi();
    }

    @Test
    @DisplayName("Una proposta in presenza valida conserva luogo e preferenze ripuliti dagli spazi")
    void inPresenzaValida() {
        PropostaAppuntamento.Dati dati = ValidazioneProposta.valida(
                inPresenza("  Sede di via Roma 1 ", "  Ingresso dal cortile  "), Modalita.IN_PRESENZA, ORA);

        assertThat(dati.modalita()).isEqualTo(Modalita.IN_PRESENZA);
        assertThat(dati.luogo()).isEqualTo("Sede di via Roma 1");
        assertThat(dati.preferenze()).isEqualTo("Ingresso dal cortile");
        assertThat(dati.dataOra()).isBetween(DATA.minusMillis(1), DATA);
    }

    @Test
    @DisplayName("A distanza non c'è luogo; preferenze vuote equivalgono ad assenti")
    void aDistanzaValida() {
        PropostaAppuntamento.Dati dati = ValidazioneProposta.valida(
                new NuovaProposta(4, Modalita.A_DISTANZA, DATA, null, "   "), Modalita.A_DISTANZA, ORA);

        assertThat(dati.luogo()).isNull();
        assertThat(dati.preferenze()).isNull();
    }

    @Test
    @DisplayName("La modalità segue l'ambito dell'assegnazione e manca solo se manca anche la proposta")
    void modalita() {
        assertThat(errori(inPresenza("Sede", null), Modalita.A_DISTANZA))
                .containsEntry("modalita", "La modalità deve corrispondere all'ambito dell'assegnazione");
        assertThat(errori(new NuovaProposta(null, Modalita.A_DISTANZA, DATA, null, null), Modalita.IN_PRESENZA))
                .containsKey("modalita");
        assertThat(errori(new NuovaProposta(null, null, DATA, "Sede", null), Modalita.IN_PRESENZA))
                .containsOnlyKeys("modalita");
        assertThatThrownBy(() -> ValidazioneProposta.valida(null, Modalita.IN_PRESENZA, ORA))
                .isInstanceOf(DatiRichiestaNonValidiException.class);
    }

    @Test
    @DisplayName("Gli errori di più campi arrivano insieme: data passata, luogo mancante, preferenze troppo lunghe")
    void erroriInsieme() {
        Map<String, String> campi = errori(new NuovaProposta(null, Modalita.IN_PRESENZA, ORA.minusSeconds(60), " ",
                "a".repeat(501)), Modalita.IN_PRESENZA);

        assertThat(campi).containsOnlyKeys("dataOra", "luogo", "preferenze");
        assertThat(campi.get("dataOra")).isEqualTo("Indica una data e un orario non ancora passati");
    }

    @Test
    @DisplayName("Senza data la proposta non è valida; il luogo a distanza è un errore, non si scarta")
    void dataEluogo() {
        assertThat(errori(new NuovaProposta(null, Modalita.IN_PRESENZA, null, "Sede", null), Modalita.IN_PRESENZA))
                .containsOnlyKeys("dataOra");
        assertThat(errori(new NuovaProposta(null, Modalita.A_DISTANZA, DATA, "Sede", null), Modalita.A_DISTANZA))
                .containsEntry("luogo", "Il luogo serve solo per un appuntamento in presenza");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"Chiamare mario.rossi@example.org", "Telefono 333 123 4567",
            "CF RSSMRA80A01F839X", "IBAN IT60X0542811101000000123456"})
    @DisplayName("Le preferenze organizzative non contengono identificativi delle persone assistite")
    void preferenzeSenzaIdentificativi(String preferenze) {
        assertThat(errori(inPresenza("Sede", preferenze), Modalita.IN_PRESENZA))
                .containsOnlyKeys("preferenze")
                .extractingByKey("preferenze").asString().startsWith("Togli email, telefoni, codici fiscali e IBAN");
    }

    @Test
    @DisplayName("Le preferenze sono testo semplice: niente caratteri di controllo")
    void preferenzeTestoSemplice() {
        assertThat(errori(inPresenza("Sede", "Mattina\u0007"), Modalita.IN_PRESENZA)).containsOnlyKeys("preferenze");
        assertThat(ValidazioneProposta.valida(inPresenza("Sede", "Mattina,\nnon il lunedì"), Modalita.IN_PRESENZA, ORA)
                .preferenze()).isEqualTo("Mattina,\nnon il lunedì");
    }
}
