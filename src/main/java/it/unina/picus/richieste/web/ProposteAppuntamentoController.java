package it.unina.picus.richieste.web;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Trattativa;
import it.unina.picus.shared.ComandoSenzaCampiJson;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Proposte di appuntamento di una richiesta, tra il Banco e l'erogatore assegnato (#398). Ogni risposta riporta lo
 * scambio aggiornato, con le azioni ammesse a chi lo consulta.
 */
@RestController
@RequestMapping(value = "/api/richieste/{id}/proposte", produces = MediaType.APPLICATION_JSON_VALUE)
class ProposteAppuntamentoController {
    private final ProposteAppuntamentoApi proposte;

    ProposteAppuntamentoController(ProposteAppuntamentoApi proposte) {
        this.proposte = proposte;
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
}
