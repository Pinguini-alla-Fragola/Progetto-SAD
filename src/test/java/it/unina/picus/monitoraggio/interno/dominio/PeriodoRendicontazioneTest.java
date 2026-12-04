package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;

/** Una sola regola per il periodo di schede, conteggi e configurazione. */
@Tag("unit")
@DisplayName("Periodo di rendicontazione")
class PeriodoRendicontazioneTest {

    @ParameterizedTest(name = "{0}-T{1} accettato")
    @CsvSource({"2000,1", "2100,4", "2026,2"})
    void limitiAmmessi(int anno, int trimestre) {
        assertThat(PeriodoRendicontazione.leggi(anno, trimestre)).isEqualTo(new Trimestre(anno, trimestre));
    }

    @ParameterizedTest(name = "{0}-T{1} rifiutato sul campo {2}")
    @CsvSource(nullValues = "null", value = {"1999,1,anno", "2101,1,anno", "0,1,anno", "null,1,anno",
            "2026,0,trimestre", "2026,5,trimestre", "2026,null,trimestre"})
    void fuoriIntervallo(Integer anno, Integer trimestre, String campo) {
        assertThatThrownBy(() -> PeriodoRendicontazione.leggi(anno, trimestre))
                .isInstanceOfSatisfying(DatiConteggiNonValidiException.class, ex -> {
                    assertThat(ex.getMessage()).isEqualTo("Periodo di riferimento non valido.");
                    assertThat(ex.campi()).containsOnlyKeys(campo);
                });
    }

    @Test
    @DisplayName("Gli errori usano i nomi dei campi di provenienza")
    void campiDiProvenienza() {
        assertThatThrownBy(() -> PeriodoRendicontazione.leggi(1999, 5, "annoFine", "trimestreFine"))
                .isInstanceOfSatisfying(DatiConteggiNonValidiException.class, ex -> assertThat(ex.campi())
                        .isEqualTo(Map.of("annoFine", "L'anno deve essere compreso tra 2000 e 2100.",
                                "trimestreFine", "Il trimestre deve essere compreso tra 1 e 4.")));
    }

    @Test
    @DisplayName("Un intervallo con gli estremi invertiti è rifiutato")
    void intervalloInvertito() {
        assertThatThrownBy(() -> PeriodoRendicontazione.verificaIntervallo(new Trimestre(2026, 2),
                new Trimestre(2026, 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Il trimestre iniziale non può essere successivo a quello finale.");
    }
}
