package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Il formato dei codici di versioni e voci è un concetto del monitoraggio, non del tracciato provvisorio delle schede. */
@Tag("unit")
@DisplayName("Formato dei codici del monitoraggio")
class CodiceMonitoraggioTest {

    private static final List<String> VALIDI = List.of("A", "9", "v1", "MINORI", "M.1_x-y", "a" + "b".repeat(63));
    private static final List<String> NON_VALIDI = Arrays.asList(null, "", " ", "_A", ".A", "-A", "con spazio",
            "àccento", "a" + "b".repeat(64));

    @Test
    @DisplayName("Da 1 a 64 caratteri, alfanumerico all'inizio e poi anche punti, trattini e underscore")
    void formato() {
        assertThat(CodiceMonitoraggio.LUNGHEZZA_MASSIMA).isEqualTo(64);
        VALIDI.forEach(codice -> assertThat(CodiceMonitoraggio.valido(codice)).as(codice).isTrue());
        NON_VALIDI.forEach(codice -> assertThat(CodiceMonitoraggio.valido(codice)).as(String.valueOf(codice)).isFalse());
    }

    @Test
    @DisplayName("Il tracciato delle schede applica lo stesso formato")
    void tracciatoDelega() {
        VALIDI.forEach(codice -> assertThat(TracciatoSchedaOperatore.codiceCategoriaValido(codice)).isTrue());
        NON_VALIDI.forEach(codice -> assertThat(TracciatoSchedaOperatore.codiceCategoriaValido(codice)).isFalse());
    }
}
