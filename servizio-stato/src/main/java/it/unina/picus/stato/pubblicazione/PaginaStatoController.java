package it.unina.picus.stato.pubblicazione;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;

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
 * qui si sostituisce soltanto l'indirizzo del link (nell'attributo letto da JavaScript e nell'{@code href} che vale senza JavaScript) «Accedi a PICUS», che sullo stesso host è {@code /login} ma su
 * un host autonomo deve puntare all'indirizzo pubblico di PICUS.
 */
@RestController
class PaginaStatoController {
    private static final String PAGINA = "pagina-stato/index.html";
    private static final String DATA_ACCESSO = "data-accesso=\"/login\"";
    private static final String LINK_ACCESSO = "href=\"/login\" data-link-accesso";

    private final String pagina;

    PaginaStatoController(ProprietaStato proprieta) {
        String accesso = HtmlUtils.htmlEscape(proprieta.urlAccesso());
        this.pagina = leggi()
                .replace(DATA_ACCESSO, "data-accesso=\"" + accesso + "\"")
                .replace(LINK_ACCESSO, "href=\"" + accesso + "\" data-link-accesso");
    }

    /** La barra finale conserva la base relativa di script, stile e dati anche dietro un prefisso del proxy. */
    @GetMapping("/stato")
    ResponseEntity<Void> percorsoCartella() {
        return ResponseEntity.status(308).location(URI.create("stato/")).build();
    }

    @GetMapping(path = {"/stato/", "/stato/index.html"}, produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> pagina() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(pagina);
    }

    private static String leggi() {
        try {
            String contenuto = new ClassPathResource(PAGINA).getContentAsString(StandardCharsets.UTF_8);
            for (String marcatore : List.of(DATA_ACCESSO, LINK_ACCESSO)) {
                if (!contenuto.contains(marcatore)) {
                    throw new IllegalStateException("La pagina di stato non ha più " + marcatore
                            + ": aggiornare PaginaStatoController");
                }
            }
            return contenuto;
        } catch (IOException e) {
            throw new UncheckedIOException("Pagina di stato non trovata: " + PAGINA, e);
        }
    }
}
