package it.unina.picus.rendicontazione.infrastruttura;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Esportazione delle tracce accesa solo con un collettore configurato.
 */
@DisplayName("Osservabilità del servizio")
class OsservabilitaTest {

    @Test
    @DisplayName("senza RENDICONTAZIONE_OTLP_URL l'esportazione OTLP è spenta")
    void senzaCollettore() {
        assertThat(Osservabilita.proprietaPredefinite(Map.of()))
            .containsEntry("management.tracing.export.otlp.enabled", "false")
            .doesNotContainKey("management.opentelemetry.tracing.export.otlp.endpoint");
        assertThat(Osservabilita.proprietaPredefinite(Map.of(Osservabilita.VARIABILE_COLLETTORE, " ")))
            .containsEntry("management.tracing.export.otlp.enabled", "false");
    }

    @Test
    @DisplayName("con il collettore le tracce vanno al suo /v1/traces")
    void conCollettore() {
        assertThat(Osservabilita.proprietaPredefinite(
            Map.of(Osservabilita.VARIABILE_COLLETTORE, "http://picus-osservabilita:4318/")))
            .containsEntry("management.tracing.export.otlp.enabled", "true")
            .containsEntry("management.opentelemetry.tracing.export.otlp.endpoint",
                "http://picus-osservabilita:4318/v1/traces");
    }

    @Test
    @DisplayName("fuori da una traccia nessun traceparent")
    void senzaTraccia() {
        assertThat(Osservabilita.traceparentCorrente(null)).isNull();
    }
}
