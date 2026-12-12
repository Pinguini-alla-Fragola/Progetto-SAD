package it.unina.picus.rendicontazione.infrastruttura;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationPredicate;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.stereotype.Component;

/**
 * Tiene fuori da tracce e metriche HTTP le richieste a {@code /actuator}: l'healthcheck di Docker ogni 10 secondi e
 * la lettura di Prometheus coprirebbero in Grafana le richieste vere da seguire. I job pianificati e le fasi di Spring
 * Security sono esclusi in {@code application.yml} ({@code management.observations.enable}).
 */
@Component
public class FiltroOsservazioni implements ObservationPredicate {

    private static final String ACTUATOR = "/actuator";

    @Override
    public boolean test(String nome, Observation.Context contesto) {
        if (contesto instanceof ServerRequestObservationContext richiesta) {
            String percorso = richiesta.getCarrier().getRequestURI();
            return !(percorso.equals(ACTUATOR) || percorso.startsWith(ACTUATOR + "/"));
        }
        return true;
    }
}
