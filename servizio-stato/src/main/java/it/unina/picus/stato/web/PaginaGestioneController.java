package it.unina.picus.stato.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pagina con cui il team gestisce incidenti e manutenzioni. La pagina è un file statico senza dati: serve la chiave
 * del team per ogni operazione, che il browser invia alle API di gestione. Il sito pubblico non la espone.
 */
@RestController
class PaginaGestioneController {
    private final String html;

    PaginaGestioneController() {
        try {
            this.html = new ClassPathResource("pagina-gestione/index.html").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Pagina di gestione non trovata", e);
        }
    }

    /** La barra finale conserva la base relativa di script, stile e chiamate. */
    @GetMapping("/gestione")
    ResponseEntity<Void> percorsoCartella() {
        return ResponseEntity.status(HttpStatus.PERMANENT_REDIRECT).location(URI.create("gestione/")).build();
    }

    @GetMapping(path = {"/gestione/", "/gestione/index.html"}, produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> mostra() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(html);
    }
}
