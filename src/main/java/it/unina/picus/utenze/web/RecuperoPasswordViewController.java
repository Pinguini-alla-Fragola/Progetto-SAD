package it.unina.picus.utenze.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Pagina del recupero della password; le sue chiamate vanno alle API di {@link RecuperoPasswordController}. */
@Controller
class RecuperoPasswordViewController {

    /**
     * Pagina di richiesta del link e di scelta della nuova password. Il link porta il token nel frammento
     * ({@code /recupera#token=...}), che il browser non invia al server: la pagina è la stessa per tutti e lo
     * script la completa dopo aver verificato il token con {@code POST /api/auth/recupera/verifica}.
     */
    @GetMapping("/recupera")
    String mostraPagina() {
        return "recupero";
    }
}
