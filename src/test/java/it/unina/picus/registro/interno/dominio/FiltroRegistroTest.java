package it.unina.picus.registro.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di unità della #376 sui criteri di consultazione del registro (story #373, criterio 5).
 *
 * Tabella decisionale sul metodo impossibile: periodo vuoto o rovesciato, insieme di operazioni vuoto, insieme di
 * esiti vuoto. Ogni criterio a null non filtra.
 */
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Criteri di consultazione del registro")
class FiltroRegistroTest {

    @Test
    @DisplayName("Senza criteri si legge tutto il registro")
    void tutto() {
        assertThat(FiltroRegistro.TUTTO).hasAllNullFieldsOrProperties();
        assertThat(FiltroRegistro.TUTTO.impossibile()).isFalse();
    }

    @ParameterizedTest(name = "dal {0} al {1}: impossibile {2}")
    @CsvSource(nullValues = "-", value = {
        "2026-12-01T00:00:00Z, 2026-12-02T00:00:00Z, false",
        "2026-12-01T00:00:00Z, 2026-12-01T00:00:00.000000001Z, false",
        "2026-12-01T00:00:00Z, 2026-12-01T00:00:00Z, true",
        "2026-12-02T00:00:00Z, 2026-12-01T00:00:00Z, true",
        "2026-12-01T00:00:00Z, -, false",
        "-, 2026-12-02T00:00:00Z, false"
    })
    @DisplayName("Un periodo con l'inizio prima della fine o aperto da un lato è possibile; uguale o rovesciato no")
    void periodo(Instant dal, Instant al, boolean impossibile) {
        assertThat(new FiltroRegistro(dal, al, null, null, null, null).impossibile()).isEqualTo(impossibile);
    }

    @Test
    @DisplayName("Un insieme vuoto di operazioni o di esiti non trova nulla; null non filtra")
    void insiemiVuoti() {
        assertThat(new FiltroRegistro(null, null, Set.of(), null, null, null).impossibile()).isTrue();
        assertThat(new FiltroRegistro(null, null, null, Set.of(), null, null).impossibile()).isTrue();
        assertThat(new FiltroRegistro(null, null, Set.of("ACCESSO"), EnumSet.of(EsitoOperazione.NEGATA),
                RuoloUtente.OPT, null).impossibile()).isFalse();
    }

    @Test
    @DisplayName("Gli insiemi sono copiati: cambiare quello passato non cambia i criteri, e i criteri non si cambiano")
    void copiaDifensiva() {
        Set<String> operazioni = new HashSet<>(Set.of("ACCESSO"));
        Set<EsitoOperazione> esiti = EnumSet.of(EsitoOperazione.NEGATA);
        FiltroRegistro filtro = new FiltroRegistro(null, null, operazioni, esiti, null, null);

        operazioni.add("USCITA");
        esiti.add(EsitoOperazione.RIUSCITA);

        assertThat(filtro.operazioni()).containsExactly("ACCESSO");
        assertThat(filtro.esiti()).containsExactly(EsitoOperazione.NEGATA);
        assertThatThrownBy(() -> filtro.operazioni().add("USCITA")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> filtro.esiti().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
}