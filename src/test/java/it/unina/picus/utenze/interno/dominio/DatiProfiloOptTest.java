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
        assertThat(DatiProfiloOpt.da("", "", "", "").referente()).isNull();
    }

    @Test
    @DisplayName("Il referente si salva ripulito")
    void referenteRipulito() {
        ReferenteOpt referente = DatiProfiloOpt.da(" Anna ", "Russo", null, "anna@esempio.it").referente();

        assertThat(referente.nome()).isEqualTo("Anna");
        assertThat(referente.cognome()).isEqualTo("Russo");
        assertThat(referente.email()).isEqualTo("anna@esempio.it");
    }

    @Test
    @DisplayName("Gli errori del referente arrivano insieme, così il modulo li mostra tutti al primo invio")
    void erroriInsieme() {
        assertThatThrownBy(() -> DatiProfiloOpt.da("Anna", "", null, "non-email"))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsEntry(ReferenteOpt.CAMPO_COGNOME, "Indica il cognome del referente")
                        .containsEntry(ReferenteOpt.CAMPO_EMAIL, "Scrivi un indirizzo email valido")
                        .hasSize(2));
    }
}
