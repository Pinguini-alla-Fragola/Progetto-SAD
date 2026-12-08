package it.unina.picus.utenze.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.ProfiliOperatore;
import it.unina.picus.utenze.interno.applicazione.ProfiliOperatore.ProfiloOperatore;
import it.unina.picus.utenze.interno.dominio.ProfiloNonValidoException;

/**
 * Profilo dell'operatore autenticato: nome e cognome. Il percorso non ha identificativi: ogni operatore legge e
 * corregge solo il proprio.
 */
@RestController
@RequestMapping(value = "/api/operatore/profilo", produces = MediaType.APPLICATION_JSON_VALUE)
class ProfiloOperatoreController {

    private final ProfiliOperatore profili;

    ProfiloOperatoreController(ProfiliOperatore profili) {
        this.profili = profili;
    }

    @GetMapping
    ProfiloOperatore profilo(IdentitaAutenticata operatore) {
        return profili.consulta(operatore);
    }

    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ProfiloOperatore aggiorna(IdentitaAutenticata operatore, @RequestBody CorpoNome corpo) {
        return profili.aggiorna(operatore, corpo.nome(), corpo.cognome());
    }

    @ExceptionHandler(ProfiloNonValidoException.class)
    ResponseEntity<ErroreApi> nonValido(ProfiloNonValidoException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), ex.campi());
    }

    /**
     * Corpo della modifica: soli nome e cognome, come testo.
     *
     * @param nome nome dell'operatore
     * @param cognome cognome dell'operatore
     */
    @JsonRigoroso(campo = "profilo", messaggio = CorpoNome.SOLO_TESTO)
    record CorpoNome(
            @FormatoJson(CorpoNome.SOLO_TESTO) String nome,
            @FormatoJson(CorpoNome.SOLO_TESTO) String cognome) {

        static final String SOLO_TESTO = "Indica soltanto nome e cognome, come testo";
    }
}
