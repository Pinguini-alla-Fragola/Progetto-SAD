package it.unina.picus.shared;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Un corpo JSON illeggibile o un parametro del tipo sbagliato rispondono 400 nel formato comune degli errori, con un
 * messaggio fisso: i dettagli del parser non arrivano al client.
 */
@Tag("unit")
@DisplayName("Errori di formato delle API: risposta comune senza i messaggi del parser")
class ErroriFormatoApiTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ControllerDiProva())
            .setControllerAdvice(new ErroriFormatoApi())
            .build();

    @Test
    @DisplayName("JSON non valido: 400 con il messaggio fisso")
    void jsonIlleggibile() throws Exception {
        mvc.perform(post("/prova").contentType(MediaType.APPLICATION_JSON).content("{\"nome\": \"segreto"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codice").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.messaggio").value(ErroriFormatoApi.FORMATO_NON_VALIDO))
                .andExpect(jsonPath("$.campi").isEmpty())
                .andExpect(content().string(not(containsString("segreto"))));
    }

    @Test
    @DisplayName("Identificativo del tipo sbagliato nel percorso: 400 con il messaggio fisso")
    void parametroDelTipoSbagliato() throws Exception {
        mvc.perform(get("/prova/non-un-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messaggio").value(ErroriFormatoApi.FORMATO_NON_VALIDO))
                .andExpect(content().string(not(containsString("non-un-uuid"))));
    }

    @RestController
    static class ControllerDiProva {

        @PostMapping("/prova")
        Map<String, Object> ricevi(@RequestBody Map<String, Object> corpo) {
            return corpo;
        }

        @GetMapping("/prova/{id}")
        String leggi(@PathVariable UUID id) {
            return id.toString();
        }
    }
}
