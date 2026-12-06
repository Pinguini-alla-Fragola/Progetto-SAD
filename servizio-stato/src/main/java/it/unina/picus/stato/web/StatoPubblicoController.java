package it.unina.picus.stato.web;

import java.time.Duration;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.stato.api.FonteStato;
import it.unina.picus.stato.api.StatoPubblico;

/**
 * Punto di pubblicazione dei dati pubblici: sola lettura, senza autenticazione. La lettura da altri host è
 * consentita da {@code ConfigurazioneSicurezza}, così la pagina può stare su un altro host statico.
 */
@RestController
class StatoPubblicoController {
    private static final CacheControl CACHE = CacheControl.maxAge(Duration.ofSeconds(15)).cachePublic();

    private final FonteStato fonte;

    StatoPubblicoController(FonteStato fonte) {
        this.fonte = fonte;
    }

    @GetMapping(path = "/stato/stato.json", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<StatoPubblico> stato() {
        return ResponseEntity.ok().cacheControl(CACHE).body(fonte.corrente());
    }
}
