package it.unina.picus.richieste.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.richieste.api.OrariTrattativaApi;
import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Trattativa;
import it.unina.picus.shared.ComandoSenzaCampiJson;
import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Proposte di appuntamento di una richiesta, tra il Banco e l'erogatore assegnato (#398). Ogni risposta riporta lo
 * scambio aggiornato, con le azioni ammesse a chi lo consulta.
 */
@RestController
@RequestMapping(value = "/api/richieste/{id}/proposte", produces = MediaType.APPLICATION_JSON_VALUE)
class ProposteAppuntamentoController {
    static final String PREFERENZE_NON_REGISTRABILI = "PREFERENZE_NON_REGISTRABILI";
    static final String PROPOSTA_NON_DISPONIBILE =
            "Non riusciamo a inviare la proposta in questo momento: riprova tra qualche minuto";

    private final ProposteAppuntamentoApi proposte;
    private final OrariTrattativaApi orari;

    ProposteAppuntamentoController(ProposteAppuntamentoApi proposte, OrariTrattativaApi orari) {
        this.proposte = proposte;
        this.orari = orari;
    }

    /** Risponde 204 quando il selettore ordinario è sufficiente, 200 con gli orari anche se da completare. */
    @GetMapping("/orari")
    ResponseEntity<List<FasciaSettimanale>> orari(IdentitaAutenticata attore, @PathVariable UUID id) {
        return orari.orari(attore, id).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * @see ProposteAppuntamentoApi#consulta
     */
    @GetMapping
    Trattativa consulta(IdentitaAutenticata attore, @PathVariable UUID id) {
        return proposte.consulta(attore, id);
    }

    /**
     * @see ProposteAppuntamentoApi#proponi
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    Trattativa proponi(IdentitaAutenticata attore, @PathVariable UUID id, @RequestBody PropostaJson corpo) {
        return proposte.proponi(attore, id, corpo.proposta());
    }

    /**
     * @see ProposteAppuntamentoApi#assenti
     */
    @PostMapping("/{numero}/assenso")
    Trattativa assenti(IdentitaAutenticata attore, @PathVariable UUID id, @PathVariable int numero,
            @RequestBody(required = false) ComandoSenzaCampiJson corpo) {
        return proposte.assenti(attore, id, numero);
    }

    /**
     * Le preferenze non si possono oscurare: la proposta non è registrata. Il codice distingue il caso dagli altri
     * {@code 503}, così la pagina può suggerire di inviare la proposta senza preferenze.
     *
     * @return {@code 503} con il codice {@value #PREFERENZE_NON_REGISTRABILI}
     */
    @ExceptionHandler(OscuramentoNonDisponibileException.class)
    ResponseEntity<ErroreApi> preferenzeNonRegistrabili() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ErroreApi(PREFERENZE_NON_REGISTRABILI, PROPOSTA_NON_DISPONIBILE, Map.of()));
    }
}
