package it.unina.picus.utenze.web;

import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.web.ContenutoAiuto.PaginaAiuto;

/**
 * Pagine del menu Aiuto (#422) per gli account di ogni ruolo. Il manuale mostra il capitolo del ruolo della sessione;
 * un contenuto non ancora pubblicato, come un nome sconosciuto, risponde 404.
 */
@Controller
class AiutoController {

    @GetMapping("/aiuto/{nome}")
    String contenuto(@PathVariable String nome, IdentitaAutenticata identita, Model modello) {
        PaginaAiuto pagina = ContenutoAiuto.pagina(nome)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        modello.addAttribute("titolo", pagina.titolo());
        modello.addAttribute("versione", pagina.pubblicazione().versione());
        modello.addAttribute("data", pagina.pubblicazione().data());
        modello.addAttribute("dataEstesa", pagina.pubblicazione().dataEstesa());
        modello.addAttribute("area", identita.ruolo().name().toLowerCase(Locale.ROOT));
        return pagina.vista();
    }
}
