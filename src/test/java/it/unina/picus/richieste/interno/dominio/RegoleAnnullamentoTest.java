package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;

@Tag("unit")
@DisplayName("Motivo dell'annullamento da registrare")
class RegoleAnnullamentoTest {

    @ParameterizedTest(name = "surrogato isolato n. {index}")
    @ValueSource(strings = {"Motivo \uD800", "Motivo \uDC00"})
    void rifiutaSurrogatiIsolatiNelMotivo(String motivo) {
        assertThatExceptionOfType(DatiRichiestaNonValidiException.class)
                .isThrownBy(() -> RegoleAnnullamento.motivoDaRegistrare(motivo))
                .satisfies(errore -> assertThat(errore.campi()).containsOnlyKeys("motivo"));
    }

    @Test
    @DisplayName("Una coppia di surrogati valida resta com'è")
    void conservaLeCoppieUnicodeValide() {
        String motivo = "Motivo \uD83D\uDE00";
        assertThat(RegoleAnnullamento.motivoDaRegistrare(motivo)).isEqualTo(motivo);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Il CF è RSSMRA85T10A562S", "Rimborso su IT60X0542811101000000123456",
            "Chiamare il 333 123 4567", "Scrivere a mario.rossi@example.org"})
    void rifiutaIdentificativiNelMotivo(String motivo) {
        assertThatExceptionOfType(DatiRichiestaNonValidiException.class)
                .isThrownBy(() -> RegoleAnnullamento.motivoDaRegistrare(motivo))
                .satisfies(errore -> assertThat(errore.campi()).containsOnlyKeys("motivo"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Il CF è RSSMRA85T10A562S", "Chiamare il 333 123 4567"})
    @DisplayName("Il controllo della forma ammette gli identificativi: un motivo oscurato li sostituisce")
    void formaSenzaControlloDegliIdentificativi(String motivo) {
        RegoleAnnullamento.controllaForma(motivo);
    }

    @ParameterizedTest
    @ValueSource(strings = {"La persona ha trovato un'altra soluzione", "Richiesta duplicata, vedi quella del 5 dicembre",
            "Erogatore non più disponibile dopo il 12/12/2026"})
    void accettaIMotiviTestuali(String motivo) {
        assertThat(RegoleAnnullamento.motivoDaRegistrare(motivo)).isEqualTo(motivo);
    }
}
