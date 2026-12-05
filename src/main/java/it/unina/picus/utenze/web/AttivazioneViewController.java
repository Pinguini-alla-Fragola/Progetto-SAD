package it.unina.picus.utenze.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Pagina di attivazione dell'account. Le chiamate della pagina vanno alle API di {@link AttivazioneController} e
 * {@link ReinvioAttivazioneController}.
 */
@Controller
class AttivazioneViewController {

    /** La pagina è la stessa per tutti: con un link valido è lo script a mostrare la scelta della password. */
    @GetMapping("/attiva")
    String mostraPaginaAttivazione(Model modello) {
        modello.addAttribute("attivazione", true);
        modello.addAttribute("endpoint", "/api/auth/attiva/reinvio");
        modello.addAttribute("endpointPassword", "/api/auth/attiva/conferma");
        return "credenziali";
    }
}
