package it.unina.picus.stato.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.stato.api.GestioneIncidenti;
import it.unina.picus.stato.api.StatoPubblico.Impatto;
import it.unina.picus.stato.api.StatoPubblico.Incidente;

/**
 * Operazioni del team sugli incidenti. L'accesso è deciso da {@code ConfigurazioneSicurezza}: qui arrivano solo
 * richieste con il token di gestione. Ogni risposta contiene l'incidente nella stessa forma dei dati pubblici.
 */
@RestController
@RequestMapping(path = "/gestione/incidenti", produces = MediaType.APPLICATION_JSON_VALUE)
class GestioneIncidentiController {
    private final GestioneIncidenti gestione;

    GestioneIncidentiController(GestioneIncidenti gestione) {
        this.gestione = gestione;
    }

    /** Gli incidenti che il team può aggiornare o risolvere: quelli aperti da lui e ancora in corso. */
    @GetMapping
    List<Incidente> inCorso() {
        return gestione.inCorso();
    }

    @PostMapping
    ResponseEntity<Incidente> apri(@RequestBody RichiestaApertura richiesta) {
        var aperto = gestione.apri(richiesta.titolo(), richiesta.impatto(), richiesta.componenti());
        return ResponseEntity.status(HttpStatus.CREATED).body(aperto);
    }

    @PostMapping("/{id}/aggiornamenti")
    Incidente aggiorna(@PathVariable String id, @RequestBody RichiestaTesto richiesta) {
        return gestione.aggiorna(id, richiesta.testo());
    }

    /** Il messaggio finale è facoltativo: senza corpo l'incidente si chiude e basta. */
    @PostMapping("/{id}/risoluzione")
    Incidente risolvi(@PathVariable String id, @RequestBody(required = false) RichiestaTesto richiesta) {
        return gestione.risolvi(id, richiesta == null ? null : richiesta.testo());
    }

    record RichiestaApertura(String titolo, Impatto impatto, List<String> componenti) {}
}
