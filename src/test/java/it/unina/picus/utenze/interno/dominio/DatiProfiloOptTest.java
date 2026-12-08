package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("unit")
@DisplayName("Dati del profilo di un'OPT: orari e referente")
class DatiProfiloOptTest {

    @Test
    @DisplayName("Gli orari si salvano su una riga, senza spazi superflui; vuoti valgono «non indicati»")
    void orariRipuliti() {
        assertThat(DatiProfiloOpt.da("  lun–ven\n9:00–13:00  ", null, null, null, null).orariApertura())
                .isEqualTo("lun–ven 9:00–13:00");
        assertThat(DatiProfiloOpt.da("   ", null, null, null, null).orariApertura()).isNull();
    }

    @Test
    @DisplayName("Senza campi del referente il profilo non ha referente")
    void senzaReferente() {
        assertThat(DatiProfiloOpt.da(null, "", "", "", "").referente()).isNull();
    }

    @ParameterizedTest(name = "orari \"{0}\" rifiutati")
    @ValueSource(strings = {"<b>lun</b>", "lun\u0007ven"})
    void orariNonTestuali(String orari) {
        assertThatThrownBy(() -> DatiProfiloOpt.da(orari, null, null, null, null))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsOnlyKeys(DatiProfiloOpt.CAMPO_ORARI)
                        .containsValue("Scrivi gli orari come testo semplice"));
    }

    @Test
    @DisplayName("Errori di orari e referente arrivano insieme, così il modulo li mostra tutti al primo invio")
    void erroriInsieme() {
        String troppo = "a".repeat(DatiProfiloOpt.LUNGHEZZA_MASSIMA_ORARI + 1);

        assertThatThrownBy(() -> DatiProfiloOpt.da(troppo, "Anna", "", null, "non-email"))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsEntry(DatiProfiloOpt.CAMPO_ORARI, "Usa al massimo 120 caratteri")
                        .containsEntry(ReferenteOpt.CAMPO_COGNOME, "Indica il cognome del referente")
                        .containsEntry(ReferenteOpt.CAMPO_EMAIL, "Scrivi un indirizzo email valido")
                        .hasSize(3));
    }
}
