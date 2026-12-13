package it.unina.picus.utenze.web;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

import it.unina.picus.utenze.web.ContenutoAiuto.PaginaAiuto;

/**
 * Pagine del menu Aiuto (#422). In demo le informative sono leggibili anche prima dell'accesso. Il manuale rimane
 * riservato e legge l'area dalla testata dell'account verificato. Un nome fuori elenco risponde 404.
 */
@Controller
class AiutoController {

    private final InformativeAiuto informative;

    AiutoController(InformativeAiuto informative) {
        this.informative = informative;
    }

    @GetMapping("/aiuto/{nome}")
    String contenuto(@PathVariable String nome, Model modello) {
        PaginaAiuto pagina = ContenutoAiuto.pagina(nome, informative.disponibili())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        modello.addAttribute("titolo", pagina.titolo());
        modello.addAttribute("data", pagina.pubblicazione().data());
        modello.addAttribute("dataEstesa", pagina.pubblicazione().dataEstesa());
        return pagina.vista();
    }
}
