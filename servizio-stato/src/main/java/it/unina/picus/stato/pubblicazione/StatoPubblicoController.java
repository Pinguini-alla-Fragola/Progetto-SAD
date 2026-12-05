package it.unina.picus.stato.pubblicazione;

import java.time.Duration;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Punto di pubblicazione dei dati pubblici: sola lettura, senza autenticazione. Con {@code CrossOrigin} la pagina
 * può essere ospitata su un altro host statico e leggere comunque questi dati.
 */
@RestController
@CrossOrigin(origins = "*", methods = RequestMethod.GET)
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
