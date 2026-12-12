package it.unina.picus.rendicontazione.infrastruttura;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Esportazione di tracce e metriche accesa solo con un collettore configurato.
 */
@DisplayName("Osservabilità del servizio")
class OsservabilitaTest {

    @Test
    @DisplayName("senza RENDICONTAZIONE_OTLP_URL l'esportazione OTLP è spenta")
    void senzaCollettore() {
        assertThat(Osservabilita.proprietaPredefinite(Map.of()))
            .containsEntry("management.tracing.export.otlp.enabled", "false")
            .containsEntry("management.otlp.metrics.export.enabled", "false")
            .doesNotContainKey("management.opentelemetry.tracing.export.otlp.endpoint")
            .doesNotContainKey("management.otlp.metrics.export.url");
        assertThat(Osservabilita.proprietaPredefinite(Map.of(Osservabilita.VARIABILE_COLLETTORE, " ")))
            .containsEntry("management.tracing.export.otlp.enabled", "false");
    }

    @Test
    @DisplayName("con il collettore tracce e metriche vanno ai suoi /v1/traces e /v1/metrics")
    void conCollettore() {
        assertThat(Osservabilita.proprietaPredefinite(
            Map.of(Osservabilita.VARIABILE_COLLETTORE, "http://picus-osservabilita:4318/")))
            .containsEntry("management.tracing.export.otlp.enabled", "true")
            .containsEntry("management.opentelemetry.tracing.export.otlp.endpoint",
                "http://picus-osservabilita:4318/v1/traces")
            .containsEntry("management.otlp.metrics.export.enabled", "true")
            .containsEntry("management.otlp.metrics.export.url", "http://picus-osservabilita:4318/v1/metrics");
    }

    @Test
    @DisplayName("fuori da una traccia nessun traceparent")
    void senzaTraccia() {
        assertThat(Osservabilita.traceparentCorrente(null)).isNull();
    }
}
