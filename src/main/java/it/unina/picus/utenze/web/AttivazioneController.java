package it.unina.picus.utenze.web;

import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService;
import it.unina.picus.utenze.interno.applicazione.PasswordNonValidaException;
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
    static final String MESSAGGIO_TOKEN = "Indica il token del link come testo.";
    static final String MESSAGGIO_PASSWORD = "Inserisci la nuova password.";

    private final AttivazioneUtenzaService attivazioneService;
    private final LimitatoreRichieste limitatoreLink;

    AttivazioneController(AttivazioneUtenzaService attivazioneService,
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
    ResponseEntity<?> verificaLink(@RequestBody VerificaLink corpo, HttpServletRequest richiestaHttp) {
        if (limitatoreLink.ammetti(richiestaHttp.getRemoteAddr()).isEmpty()) {
            return ErroreApi.risposta(HttpStatus.TOO_MANY_REQUESTS, MESSAGGIO_TROPPI_TENTATIVI);
        }
        boolean valido = corpo.token() instanceof String token && !token.isBlank()
                && attivazioneService.isTokenValido(token);
        return ResponseEntity.ok(Map.of("valido", valido));
    }

    /**
     * Corpo della scelta della password con il link. Token e password non compaiono nel testo del record, così non
     * finiscono nei log.
     *
     * @param token token del link
     * @param nuovaPassword password scelta
     */
    @JsonRigoroso(campo = "token", messaggio = MESSAGGIO_TOKEN)
    record RichiestaAttivazione(@FormatoJson(MESSAGGIO_TOKEN) String token,
            @FormatoJson(MESSAGGIO_PASSWORD) String nuovaPassword) {
        @Override
        public String toString() {
            return "RichiestaAttivazione[...]";
        }
    }

    @PostMapping("/api/auth/attiva/conferma")
    @ResponseBody
    ResponseEntity<?> confermaAttivazione(@RequestBody RichiestaAttivazione body) {
        try {
            attivazioneService.attivaAccount(body.token(), body.nuovaPassword());
            return ResponseEntity.ok(Map.of(
                    "messaggio", "Account attivato con successo. Ora puoi accedere da Accedi."
            ));
        } catch (TokenAttivazioneNonValidoException | PasswordNonValidaException ex) {
            return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage());
        }
    }
}
