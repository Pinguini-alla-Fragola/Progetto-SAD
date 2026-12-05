package it.unina.picus.stato.registro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ComponenteMonitoratoTest {
    private static final URI HEALTH = URI.create("http://picus-webapp:8080/actuator/health");

    @Test
    void accettaUnComponenteValido() {
        ComponenteMonitorato componente = new ComponenteMonitorato("rizzo-pii", "RizzoPII", HEALTH, false);

        assertThat(componente.id()).isEqualTo("rizzo-pii");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Picus", "picus_db", "-picus", "picus-", "picus db"})
    void rifiutaUnIdentificativoNonValido(String id) {
        assertThatThrownBy(() -> new ComponenteMonitorato(id, "PICUS", HEALTH, true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rifiutaNomeVuotoEIndirizzoNonHttp() {
        assertThatThrownBy(() -> new ComponenteMonitorato("picus", " ", HEALTH, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ComponenteMonitorato("picus", "PICUS", URI.create("file:///etc/passwd"), true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ComponenteMonitorato("picus", "PICUS", null, true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ilRegistroRifiutaComponentiDuplicatiOVuoti() {
        ComponenteMonitorato picus = new ComponenteMonitorato("picus", "PICUS", HEALTH, true);

        assertThatThrownBy(() -> new ProprietaStato(List.of(picus, picus), Duration.ofMinutes(5)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("duplicato");
        assertThatThrownBy(() -> new ProprietaStato(List.of(), Duration.ofMinutes(5)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProprietaStato(List.of(picus), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
