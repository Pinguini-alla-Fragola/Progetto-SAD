package it.unina.picus.shared;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Gli errori che Spring rileva prima del controller, o che il controller segnala con uno stato, rispondono alle
 * richieste di API nel formato comune {@link ErroreApi} con un messaggio fisso (#209). Le pagine restano a Spring e
 * quindi alla pagina di errore di PICUS.
 */
@Tag("unit")
@DisplayName("Errori delle richieste di API prima del controller: formato comune (#209)")
class ErroriRichiesteApiTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ControllerDiProva())
            .setControllerAdvice(new ErroriFormatoApi(), new ErroriRichiesteApi())
            .build();

    @Test
    @DisplayName("Corpo non JSON: 415 con il messaggio fisso e i formati accettati")
    void tipoNonSupportato() throws Exception {
        var risposta = mvc.perform(post("/api/prova").contentType(MediaType.TEXT_PLAIN).content("nome=segreto"));

        assertErroreApi(risposta, HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErroriRichiesteApi.TIPO_NON_SUPPORTATO)
                .andExpect(header().string("Accept", containsString(MediaType.APPLICATION_JSON_VALUE)))
                .andExpect(content().string(not(containsString("segreto"))));
    }

    @Test
    @DisplayName("Metodo non previsto: 405 con il messaggio fisso e i metodi ammessi")
    void metodoNonAmmesso() throws Exception {
        var risposta = mvc.perform(delete("/api/prova"));

        assertErroreApi(risposta, HttpStatus.METHOD_NOT_ALLOWED, ErroriRichiesteApi.METODO_NON_AMMESSO)
                .andExpect(header().string("Allow", containsString("POST")));
    }

    @Test
    @DisplayName("Indirizzo di API senza controller: 404 con il messaggio fisso")
    void indirizzoInesistente() throws Exception {
        var risposta = mvc.perform(get("/api/inesistente"));

        assertErroreApi(risposta, HttpStatus.NOT_FOUND, ErroriRichiesteApi.NON_TROVATA)
                .andExpect(content().string(not(containsString("inesistente"))));
    }

    @Test
    @DisplayName("Risorsa statica mancante sotto /api: 404 con il messaggio fisso")
    void risorsaMancante() throws Exception {
        assertErroreApi(mvc.perform(get("/api/prova/risorsa")), HttpStatus.NOT_FOUND, ErroriRichiesteApi.NON_TROVATA);
    }

    @Test
    @DisplayName("Parametro obbligatorio mancante: 400 con il messaggio fisso")
    void parametroMancante() throws Exception {
        var risposta = mvc.perform(get("/api/prova"));

        assertErroreApi(risposta, HttpStatus.BAD_REQUEST, ErroriRichiesteApi.NON_VALIDA)
                .andExpect(content().string(not(containsString("testo"))));
    }

    @Test
    @DisplayName("Stato scelto dal controller con un motivo: lo stesso stato con il motivo di PICUS")
    void statoConMotivo() throws Exception {
        assertErroreApi(mvc.perform(get("/api/prova/troppe")), HttpStatus.BAD_REQUEST, "Troppe voci di prova");
    }

    @Test
    @DisplayName("Stato scelto dal controller senza motivo: il messaggio fisso dello stato")
    void statoSenzaMotivo() throws Exception {
        assertErroreApi(mvc.perform(post("/api/prova/modulo")), HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ErroriRichiesteApi.TIPO_NON_SUPPORTATO);
    }

    @Test
    @DisplayName("Stato senza messaggio dedicato: il messaggio generico")
    void statoSenzaMessaggioDedicato() throws Exception {
        assertErroreApi(mvc.perform(get("/api/prova/conflitto")), HttpStatus.CONFLICT,
                ErroriRichiesteApi.NON_RIUSCITA);
    }

    @Test
    @DisplayName("Una pagina che non esiste resta a Spring: 404 senza il corpo delle API")
    void paginaInesistente() throws Exception {
        mvc.perform(get("/pagina-inesistente").accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andExpect(content().string(not(containsString("codice"))));
    }

    @Test
    @DisplayName("Una pagina con un parametro mancante resta a Spring: 400 senza il corpo delle API")
    void paginaSenzaParametro() throws Exception {
        mvc.perform(get("/pagina").accept(MediaType.TEXT_HTML))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(not(containsString("codice"))));
    }

    private static ResultActions assertErroreApi(ResultActions risposta, HttpStatus stato, String messaggio)
            throws Exception {
        return risposta.andExpect(status().is(stato.value()))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codice").value(stato.name()))
                .andExpect(jsonPath("$.messaggio").value(messaggio))
                .andExpect(jsonPath("$.campi").isEmpty());
    }

    @RestController
    static class ControllerDiProva {

        @PostMapping(value = "/api/prova", consumes = MediaType.APPLICATION_JSON_VALUE)
        Map<String, Object> ricevi(@RequestBody Map<String, Object> corpo) {
            return corpo;
        }

        @GetMapping("/api/prova")
        String cerca(@RequestParam String testo) {
            return testo;
        }

        @GetMapping("/api/prova/risorsa")
        String risorsa() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "/api/prova/risorsa", "api/prova/risorsa");
        }

        @GetMapping("/api/prova/troppe")
        String troppe() {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Troppe voci di prova");
        }

        @PostMapping("/api/prova/modulo")
        String modulo() {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        }

        @GetMapping("/api/prova/conflitto")
        String conflitto() {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }

        @GetMapping("/pagina")
        String pagina(@RequestParam String testo) {
            return testo;
        }
    }
}
