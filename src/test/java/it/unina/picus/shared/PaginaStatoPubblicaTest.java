package it.unina.picus.shared;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * La pagina sullo stato dei servizi si apre senza sessione; fuori da {@code /stato/} la regola non apre nulla.
 */
@IntegrazionePostgresql
@DisplayName("Pagina pubblica sullo stato dei servizi")
class PaginaStatoPubblicaTest {

    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("Senza sessione GET /stato/index.html risponde 200 con la pagina")
    void paginaSenzaSessione() throws Exception {
        mvc.perform(get("/stato/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(Matchers.containsString("<h1>Stato dei servizi</h1>")));
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/stato/stato.js", "/stato/stato.css"})
    @DisplayName("Senza sessione si caricano anche script e stile della pagina")
    void risorseSenzaSessione(String percorso) throws Exception {
        mvc.perform(get(percorso)).andExpect(status().isOk());
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/banco/dashboard", "/statoservizi"})
    @DisplayName("Senza sessione le altre pagine, anche con un nome simile, rimandano al login")
    void altrePagineRichiedonoAccesso(String percorso) throws Exception {
        mvc.perform(get(percorso))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    @DisplayName("Senza sessione una API protetta risponde 401")
    void apiRichiedeAccesso() throws Exception {
        mvc.perform(get("/api/richieste/mie").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }
}
