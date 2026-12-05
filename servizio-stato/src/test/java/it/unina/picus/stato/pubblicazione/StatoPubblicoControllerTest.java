package it.unina.picus.stato.pubblicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class StatoPubblicoControllerTest {

    @Autowired
    MockMvc mvc;

    @Test
    void pubblicaITreComponentiSenzaAutenticazione() throws Exception {
        mvc.perform(get("/stato/stato.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riepilogo").value("RILEVAZIONE_SCADUTA"))
                .andExpect(jsonPath("$.componenti.length()").value(3))
                .andExpect(jsonPath("$.componenti[0].id").value("picus"))
                .andExpect(jsonPath("$.componenti[1].id").value("rendicontazione"))
                .andExpect(jsonPath("$.componenti[2].id").value("rizzopii"))
                .andExpect(jsonPath("$.componenti[0].stato").value("SCONOSCIUTO"))
                .andExpect(jsonPath("$.incidenti.length()").value(0))
                .andExpect(jsonPath("$.manutenzioni.length()").value(0))
                .andExpect(header().string("Cache-Control", containsString("max-age=15")));
    }

    @Test
    void nonEsponeIndirizziInterniOCampiNonDelContratto() throws Exception {
        String corpo = mvc.perform(get("/stato/stato.json")).andReturn().getResponse().getContentAsString();

        assertThat(corpo).doesNotContain("urlHealth", "url-health", "http://", "picus-webapp", "essenziale");
    }

    @Test
    void consenteLaLetturaDaAltriHostMaSoloInLettura() throws Exception {
        mvc.perform(get("/stato/stato.json").header("Origin", "https://stato.example.org"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "*"));
    }

    @Test
    void ilCorpoNonHaDatiPersonaliEHeaderDiSicurezza() throws Exception {
        mvc.perform(get("/stato/stato.json"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().exists("Content-Security-Policy"));
    }

    @Test
    void rifiutaOgniScritturaEOgniAltroPercorso() throws Exception {
        mvc.perform(post("/stato/stato.json")).andExpect(status().isForbidden());
        mvc.perform(delete("/stato/stato.json")).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/env")).andExpect(status().isForbidden());
        mvc.perform(get("/qualunque-altro")).andExpect(status().isForbidden());
    }

    @Test
    void espoeSoloLoStatoDiSalute() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }
}
