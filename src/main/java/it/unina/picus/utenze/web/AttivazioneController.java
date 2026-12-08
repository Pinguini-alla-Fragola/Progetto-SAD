package it.unina.picus.utenze.web;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService;
import it.unina.picus.utenze.interno.applicazione.PasswordNonValidaException;
import it.unina.picus.utenze.interno.applicazione.TokenAttivazioneNonValidoException;
import jakarta.servlet.http.HttpServletRequest;

/**
 * API dell'attivazione dell'account con il link ricevuto per email: verifica del link e scelta della password.
 *
 * <p>Il link porta il token nel frammento ({@code /attiva#token=...}), che il browser non invia al server: il
 * token non finisce nei log di accesso né nell'header Referer. La pagina ({@link AttivazioneViewController}) lo
 * legge e lo verifica con {@code POST /api/auth/attiva/verifica}; la richiesta {@code GET /attiva} non riceve mai
 * il token. Gli errori seguono il formato comune delle API, anche per un corpo JSON illeggibile.</p>
 */
@RestController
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

    /** Il token resta un valore JSON generico fino al controllo del tipo: un numero o un booleano non diventano testo. */
    record VerificaLink(Object token) {
        @Override
        public String toString() {
            return "VerificaLink[...]";
        }
    }

    /**
     * Dice se il link di attivazione si può ancora usare, senza consumarlo. Un link valido risponde anche con l'email
     * dell'account, che la pagina mostra in sola lettura; un link scaduto, già usato o inventato risponde allo stesso
     * modo, {@code valido: false}, senza altri dati. Le verifiche sono limitate per indirizzo IP.
     */
    @PostMapping("/api/auth/attiva/verifica")
    ResponseEntity<?> verificaLink(@RequestBody VerificaLink corpo, HttpServletRequest richiestaHttp) {
        if (limitatoreLink.ammetti(richiestaHttp.getRemoteAddr()).isEmpty()) {
            return ErroreApi.risposta(HttpStatus.TOO_MANY_REQUESTS, MESSAGGIO_TROPPI_TENTATIVI);
        }
        String token = corpo.token() instanceof String testo ? testo : null;
        return ResponseEntity.ok(attivazioneService.emailDaAttivare(token)
                .map(email -> new EsitoVerifica(true, email))
                .orElse(EsitoVerifica.NON_VALIDO));
    }

    /**
     * Esito della verifica del link. L'email c'è solo con un link valido: un link non valido non dice nulla
     * dell'account.
     *
     * @param valido se il link si può ancora usare
     * @param email email dell'account da attivare, assente se il link non è valido
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record EsitoVerifica(boolean valido, String email) {
        static final EsitoVerifica NON_VALIDO = new EsitoVerifica(false, null);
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
