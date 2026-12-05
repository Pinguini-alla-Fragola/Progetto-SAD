package it.unina.picus.stato.pubblicazione;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import it.unina.picus.stato.registro.ProprietaStato;

/**
 * Serve la pagina di stato di PICUS con il link di accesso configurato. La pagina resta una sola, quella di PICUS:
 * qui si sostituisce soltanto l'indirizzo del link «Accedi a PICUS», che sullo stesso host è {@code /login} ma su
 * un host autonomo deve puntare all'indirizzo pubblico di PICUS.
 */
@RestController
class PaginaStatoController {
    private static final String PAGINA = "static/stato/index.html";
    private static final String ACCESSO_ORIGINALE = "data-accesso=\"/login\"";

    private final String pagina;

    PaginaStatoController(ProprietaStato proprieta) {
        this.pagina = leggi().replace(ACCESSO_ORIGINALE,
                "data-accesso=\"" + HtmlUtils.htmlEscape(proprieta.urlAccesso()) + "\"");
    }

    @GetMapping(path = {"/stato", "/stato/", "/stato/index.html"}, produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> pagina() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(pagina);
    }

    private static String leggi() {
        try {
            String contenuto = new ClassPathResource(PAGINA).getContentAsString(StandardCharsets.UTF_8);
            if (!contenuto.contains(ACCESSO_ORIGINALE)) {
                throw new IllegalStateException("La pagina di stato non ha più " + ACCESSO_ORIGINALE
                        + ": aggiornare PaginaStatoController");
            }
            return contenuto;
        } catch (IOException e) {
            throw new UncheckedIOException("Pagina di stato non trovata: " + PAGINA, e);
        }
    }
}
