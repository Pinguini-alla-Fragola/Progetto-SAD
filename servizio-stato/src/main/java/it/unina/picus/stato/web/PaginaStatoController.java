package it.unina.picus.stato.web;

import java.net.URI;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.stato.interno.applicazione.PaginaStato;

/** Punto di pubblicazione della pagina di stato. */
@RestController
class PaginaStatoController {
    private final PaginaStato paginaStato;

    PaginaStatoController(PaginaStato paginaStato) {
        this.paginaStato = paginaStato;
    }

    /** La barra finale conserva la base relativa di script, stile e dati anche dietro un prefisso del proxy. */
    @GetMapping("/stato")
    ResponseEntity<Void> percorsoCartella() {
        return ResponseEntity.status(HttpStatus.PERMANENT_REDIRECT).location(URI.create("stato/")).build();
    }

    @GetMapping(path = {"/stato/", "/stato/index.html"}, produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> mostra() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(paginaStato.html());
    }
}
