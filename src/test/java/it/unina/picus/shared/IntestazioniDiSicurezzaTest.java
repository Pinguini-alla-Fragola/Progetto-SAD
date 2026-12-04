package it.unina.picus.shared;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Header di sicurezza delle risposte: CSP con direttive esplicite, Permissions-Policy che lascia solo lo schermo
 * intero della mappa, Cross-Origin-Opener-Policy e HSTS solo su HTTPS.
 */
@IntegrazionePostgresql
@DisplayName("Header di sicurezza delle pagine")
class IntestazioniDiSicurezzaTest {

    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("La pagina di accesso porta CSP, Permissions-Policy, COOP e Referrer-Policy")
    void headerDellaPaginaDiAccesso() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", allOf(
                        containsString("default-src 'self'"), containsString("object-src 'none'"),
                        containsString("base-uri 'self'"), containsString("form-action 'self'"),
                        containsString("frame-ancestors 'none'"))))
                .andExpect(header().string("Permissions-Policy", allOf(
                        containsString("camera=()"), containsString("microphone=()"),
                        containsString("geolocation=()"), containsString("payment=()"),
                        containsString("fullscreen=(self)"))))
                .andExpect(header().string("Cross-Origin-Opener-Policy", "same-origin"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().doesNotExist("Strict-Transport-Security"));
    }

    @Test
    @DisplayName("Su HTTPS la risposta porta anche HSTS")
    void hstsSoloSuHttps() throws Exception {
        mvc.perform(get("/login").secure(true))
                .andExpect(status().isOk())
                .andExpect(header().string("Strict-Transport-Security", containsString("max-age=")));
    }
}
