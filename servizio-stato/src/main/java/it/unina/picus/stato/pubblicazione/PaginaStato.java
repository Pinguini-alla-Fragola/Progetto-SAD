package it.unina.picus.stato.pubblicazione;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import it.unina.picus.stato.registro.ProprietaStato;

/**
 * La pagina di stato di PICUS pronta da servire. La pagina resta una sola, quella di PICUS: qui si sostituisce
 * soltanto l'indirizzo del link «Accedi a PICUS», che sullo stesso host è {@code /login} ma su un host autonomo deve
 * puntare all'indirizzo pubblico di PICUS. Il link compare due volte: nell'attributo letto da JavaScript e
 * nell'{@code href} che vale senza JavaScript.
 */
@Component
class PaginaStato {
    private static final String RISORSA = "pagina-stato/index.html";
    private static final Map<String, String> ACCESSI = Map.of(
            "data-accesso=\"/login\"", "data-accesso=\"%s\"",
            "href=\"/login\" data-link-accesso", "href=\"%s\" data-link-accesso");

    private final String html;

    PaginaStato(ProprietaStato proprieta) {
        this.html = conAccesso(leggi(), HtmlUtils.htmlEscape(proprieta.urlAccesso()));
    }

    String html() {
        return html;
    }

    private static String conAccesso(String modello, String accesso) {
        String risultato = modello;
        for (Map.Entry<String, String> sostituzione : ACCESSI.entrySet()) {
            if (!risultato.contains(sostituzione.getKey())) {
                throw new IllegalStateException("La pagina di stato non ha più " + sostituzione.getKey()
                        + ": aggiornare PaginaStato");
            }
            risultato = risultato.replace(sostituzione.getKey(), sostituzione.getValue().formatted(accesso));
        }
        return risultato;
    }

    private static String leggi() {
        try {
            return new ClassPathResource(RISORSA).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Pagina di stato non trovata: " + RISORSA, e);
        }
    }
}
