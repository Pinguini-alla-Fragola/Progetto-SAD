package it.unina.picus.utenze.web;

import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;

import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService;
import it.unina.picus.utenze.interno.applicazione.TokenAttivazioneNonValidoException;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Attivazione dell'account con il link ricevuto per email.
 *
 * <p>Il link porta il token nel frammento ({@code /attiva#token=...}), che il browser non invia al server: il
 * token non finisce nei log di accesso né nell'header Referer. La pagina lo legge e lo
 * verifica con {@code POST /api/auth/attiva/verifica}; la richiesta {@code GET /attiva} non riceve mai il token.</p>
 */
@Controller
class AttivazioneController {

    static final String MESSAGGIO_TROPPI_TENTATIVI =
            "Hai fatto troppi tentativi con i link di attivazione. Riprova tra qualche minuto.";

    private final Optional<AttivazioneUtenzaService> attivazioneService;
    private final LimitatoreRichieste limitatoreLink;

    AttivazioneController(Optional<AttivazioneUtenzaService> attivazioneService,
            @Qualifier(ConfigurazioneLimitatori.USO_LINK_ATTIVAZIONE) LimitatoreRichieste limitatoreLink) {
        this.attivazioneService = attivazioneService;
        this.limitatoreLink = limitatoreLink;
    }

    /** La pagina è la stessa per tutti: con un link valido è lo script a mostrare la scelta della password. */
    @GetMapping("/attiva")
    String mostraPaginaAttivazione(Model modello) {
        modello.addAttribute("attivazione", true);
        modello.addAttribute("endpoint", "/api/auth/attiva/reinvio");
        modello.addAttribute("endpointPassword", "/api/auth/attiva/conferma");
        return "credenziali";
    }

    /** Il token resta un valore JSON generico fino al controllo del tipo: un numero o un booleano non diventano testo. */
    record VerificaLink(Object token) {
        @Override
        public String toString() {
            return "VerificaLink[...]";
        }
    }

    /**
     * Dice se il link di attivazione si può ancora usare, senza consumarlo. Un link scaduto, già usato o inventato
     * risponde allo stesso modo, {@code valido: false}. Le verifiche sono limitate per indirizzo IP.
     */
    @PostMapping("/api/auth/attiva/verifica")
    @ResponseBody
    ResponseEntity<Map<String, Object>> verificaLink(@RequestBody VerificaLink corpo, HttpServletRequest richiestaHttp) {
        if (limitatoreLink.ammetti(richiestaHttp.getRemoteAddr()).isEmpty()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("messaggio", MESSAGGIO_TROPPI_TENTATIVI));
        }
        boolean valido = corpo.token() instanceof String token && !token.isBlank()
                && attivazioneService.map(s -> s.isTokenValido(token)).orElse(false);
        return ResponseEntity.ok(Map.of("valido", valido));
    }

    record RichiestaAttivazione(String token, String nuovaPassword) {}

    @PostMapping("/api/auth/attiva/conferma")
    @ResponseBody
    ResponseEntity<?> confermaAttivazione(@RequestBody RichiestaAttivazione body) {
        if (attivazioneService.isEmpty()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("messaggio", "Funzionalità non disponibile nel profilo skeleton"));
        }

        try {
            attivazioneService.get().attivaAccount(body.token(), body.nuovaPassword());
            return ResponseEntity.ok(Map.of(
                    "messaggio", "Account attivato con successo. Ora puoi accedere da Accedi."
            ));
        } catch (TokenAttivazioneNonValidoException | IllegalArgumentException ex) {
            return ResponseEntity.badRequest()
                    .body(Map.of("messaggio", ex.getMessage()));
        }
    }
}
