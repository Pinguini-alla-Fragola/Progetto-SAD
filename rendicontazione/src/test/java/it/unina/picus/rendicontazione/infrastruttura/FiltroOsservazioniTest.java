package it.unina.picus.rendicontazione.infrastruttura;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.observation.Observation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Le richieste a /actuator non producono tracce né metriche HTTP; le altre sì.
 */
@DisplayName("Filtro delle osservazioni")
class FiltroOsservazioniTest {

    private final FiltroOsservazioni filtro = new FiltroOsservazioni();

    @Test
    @DisplayName("healthcheck e Prometheus esclusi")
    void actuatorEscluso() {
        assertThat(filtro.test("http.server.requests", richiesta("/actuator/health/readiness"))).isFalse();
        assertThat(filtro.test("http.server.requests", richiesta("/actuator/prometheus"))).isFalse();
        assertThat(filtro.test("http.server.requests", richiesta("/actuator"))).isFalse();
    }

    @Test
    @DisplayName("API e altre osservazioni incluse")
    void restoIncluso() {
        assertThat(filtro.test("http.server.requests", richiesta("/api/monitoraggio/schede"))).isTrue();
        assertThat(filtro.test("http.server.requests", richiesta("/actuatore"))).isTrue();
        assertThat(filtro.test("spring.rabbit.listener", new Observation.Context())).isTrue();
    }

    private static ServerRequestObservationContext richiesta(String percorso) {
        MockHttpServletRequest richiesta = new MockHttpServletRequest("GET", percorso);
        return new ServerRequestObservationContext(richiesta, new MockHttpServletResponse());
    }
}
