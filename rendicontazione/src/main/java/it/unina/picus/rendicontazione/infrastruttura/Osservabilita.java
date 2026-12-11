package it.unina.picus.rendicontazione.infrastruttura;

import java.util.Map;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;

/**
 * Tracce, metriche e contesto W3C del servizio. L'esportazione OTLP parte solo se {@code RENDICONTAZIONE_OTLP_URL}
 * indica un collettore (in Compose il profilo {@code osservabilita}); senza, le tracce restano negli header e nei log e
 * le metriche solo su {@code /actuator/prometheus}.
 */
public final class Osservabilita {

    /** Variabile d'ambiente con l'indirizzo HTTP del collettore OpenTelemetry, per esempio {@code http://otel:4318}. */
    public static final String VARIABILE_COLLETTORE = "RENDICONTAZIONE_OTLP_URL";

    private static final String TRACCE_ATTIVE = "management.tracing.export.otlp.enabled";
    private static final String METRICHE_ATTIVE = "management.otlp.metrics.export.enabled";

    private Osservabilita() {
    }

    /**
     * Proprietà predefinite dell'applicazione ricavate dall'ambiente: con un collettore tracce e metriche vanno ai suoi
     * endpoint {@code /v1/traces} e {@code /v1/metrics}, altrimenti l'esportazione è spenta, così il servizio non
     * prova a contattare un indirizzo inesistente.
     *
     * @param ambiente variabili d'ambiente del processo
     * @return proprietà a precedenza minima, sovrascrivibili da file e variabili
     */
    public static Map<String, Object> proprietaPredefinite(Map<String, String> ambiente) {
        String collettore = ambiente.getOrDefault(VARIABILE_COLLETTORE, "").strip();
        if (collettore.isEmpty()) {
            return Map.of(TRACCE_ATTIVE, "false", METRICHE_ATTIVE, "false");
        }
        String base = collettore.endsWith("/") ? collettore.substring(0, collettore.length() - 1) : collettore;
        return Map.of(
            TRACCE_ATTIVE, "true",
            "management.opentelemetry.tracing.export.otlp.endpoint", base + "/v1/traces",
            METRICHE_ATTIVE, "true",
            "management.otlp.metrics.export.url", base + "/v1/metrics");
    }

    /**
     * Header {@code traceparent} della traccia in corso, da salvare con un evento perché chi lo riceve continui la
     * stessa traccia anche se il relay lo pubblica più tardi.
     *
     * @param tracciatore tracciatore di Micrometer, se presente
     * @return valore W3C {@code 00-<trace>-<span>-<flag>}, oppure {@code null} fuori da una traccia
     */
    public static String traceparentCorrente(Tracer tracciatore) {
        if (tracciatore == null) {
            return null;
        }
        Span corrente = tracciatore.currentSpan();
        if (corrente == null) {
            return null;
        }
        TraceContext contesto = corrente.context();
        boolean campionata = Boolean.TRUE.equals(contesto.sampled());
        return "00-" + contesto.traceId() + "-" + contesto.spanId() + "-" + (campionata ? "01" : "00");
    }
}
