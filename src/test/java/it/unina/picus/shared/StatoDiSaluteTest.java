package it.unina.picus.shared;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Stato di salute per l'healthcheck di Docker: {@code /actuator/health} risponde senza sessione e senza dettagli
 * (né componenti né versioni); nessun altro endpoint di Actuator è esposto, neppure a un utente autenticato.
 */
@IntegrazionePostgresql
@DisplayName("Stato di salute: solo health, pubblico e senza dettagli")
class StatoDiSaluteTest {

    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("Senza sessione lo stato di salute risponde UP e nient'altro")
    void statoSenzaDettagli() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"status\":\"UP\"}"));
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/actuator", "/actuator/env", "/actuator/info", "/actuator/metrics",
            "/actuator/health/db", "/actuator/heapdump"})
    @DisplayName("Gli altri endpoint di Actuator non esistono, neppure per il Banco")
    void altriEndpointNonEsposti(String percorso) throws Exception {
        mvc.perform(get(percorso).with(user("banco-salute").roles("BANCO")))
                .andExpect(status().isNotFound());
    }
}
