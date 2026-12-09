package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
@DisplayName("Dati del profilo di un'OPT: referente")
class DatiProfiloOptTest {

    @Test
    @DisplayName("Senza campi del referente il profilo non ha referente")
    void senzaReferente() {
        assertThat(DatiProfiloOpt.da("", "", "").referente()).isNull();
    }

    @Test
    @DisplayName("Il referente si salva ripulito")
    void referenteRipulito() {
        ReferenteOpt referente = DatiProfiloOpt.da(" Anna ", "Russo", " 081  555 0123 ").referente();

        assertThat(referente.nome()).isEqualTo("Anna");
        assertThat(referente.cognome()).isEqualTo("Russo");
        assertThat(referente.telefono()).isEqualTo("081 555 0123");
    }

    @Test
    @DisplayName("Gli errori del referente arrivano insieme, così il modulo li mostra tutti al primo invio")
    void erroriInsieme() {
        assertThatThrownBy(() -> DatiProfiloOpt.da("Anna", "", "081-5550123"))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsEntry(ReferenteOpt.CAMPO_COGNOME, "Indica il cognome del referente")
                        .containsEntry(ReferenteOpt.CAMPO_TELEFONO, "Usa solo cifre e spazi, con il + davanti se serve")
                        .hasSize(2));
    }
}
