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
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.SceltaAttivazione;
import it.unina.picus.utenze.interno.applicazione.PasswordNonValidaException;
import it.unina.picus.utenze.interno.applicazione.TerminiNonAccettatiException;
import it.unina.picus.utenze.interno.applicazione.TokenAttivazioneNonValidoException;
import jakarta.servlet.http.HttpServletRequest;

/**
 * API dell'attivazione dell'account con il link ricevuto per email: verifica del link e scelta della password.
 *
 * <p>Il link porta il token nel frammento ({@code /attiva#token=...}), che il browser non invia al server: il
 * token non finisce nei log di accesso né nell'header Referer. La pagina ({@link AttivazioneViewController}) lo
 * legge e lo verifica con {@code POST /api/auth/attiva/verifica}; la richiesta {@code GET /attiva} non riceve mai
 * il token. Gli errori seguono il formato comune delle API, anche per un corpo JSON illeggibile.</p>
 *
 * <p>Per OPT e operatori la verifica dice di mostrare i Termini e l'informativa con le due caselle (#262): la conferma
 * porta le scelte e senza i Termini accettati l'account resta in attesa.</p>
 */
@RestController
class AttivazioneController {

    static final String MESSAGGIO_TROPPI_TENTATIVI =
            "Hai fatto troppi tentativi con i link di attivazione. Riprova tra qualche minuto.";
    static final String MESSAGGIO_TOKEN = "Indica il token del link come testo.";
    static final String MESSAGGIO_PASSWORD = "Inserisci la nuova password.";
    static final String MESSAGGIO_SCELTA = "Indica la scelta con vero o falso.";
    static final String CAMPO_TERMINI = "accettaTermini";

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
        return ResponseEntity.ok(attivazioneService.daAttivare(token)
                .map(account -> new EsitoVerifica(true, account.email(), account.consensiRichiesti()))
                .orElse(EsitoVerifica.NON_VALIDO));
    }

    /**
     * Esito della verifica del link. Email e testi da accettare ci sono solo con un link valido: un link non valido
     * non dice nulla dell'account.
     *
     * @param valido se il link si può ancora usare
     * @param email email dell'account da attivare, assente se il link non è valido
     * @param consensiRichiesti {@code true} se la pagina mostra Termini, informativa e le due caselle (OPT e
     *                          operatori), assente se il link non è valido
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record EsitoVerifica(boolean valido, String email, Boolean consensiRichiesti) {
        static final EsitoVerifica NON_VALIDO = new EsitoVerifica(false, null, null);
    }

    /**
     * Corpo della scelta della password con il link. Token e password non compaiono nel testo del record, così non
     * finiscono nei log. Le due scelte valgono per OPT e operatori; una scelta assente vale come casella non spuntata.
     *
     * @param token token del link
     * @param nuovaPassword password scelta
     * @param accettaTermini {@code true} se accetta i Termini e condizioni
     * @param consensoMisurazione {@code true} se acconsente alla misurazione delle aperture delle email
     */
    @JsonRigoroso(campo = "token", messaggio = MESSAGGIO_TOKEN)
    record RichiestaAttivazione(@FormatoJson(MESSAGGIO_TOKEN) String token,
            @FormatoJson(MESSAGGIO_PASSWORD) String nuovaPassword,
            @FormatoJson(MESSAGGIO_SCELTA) Boolean accettaTermini,
            @FormatoJson(MESSAGGIO_SCELTA) Boolean consensoMisurazione) {

        SceltaAttivazione scelte() {
            return new SceltaAttivazione(Boolean.TRUE.equals(accettaTermini), Boolean.TRUE.equals(consensoMisurazione));
        }

        @Override
        public String toString() {
            return "RichiestaAttivazione[...]";
        }
    }

    @PostMapping("/api/auth/attiva/conferma")
    ResponseEntity<?> confermaAttivazione(@RequestBody RichiestaAttivazione body) {
        try {
            attivazioneService.attivaAccount(body.token(), body.nuovaPassword(), body.scelte());
            return ResponseEntity.ok(new MessaggioJson("Account attivato con successo. Ora puoi accedere da Accedi."));
        } catch (TokenAttivazioneNonValidoException | PasswordNonValidaException ex) {
            return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (TerminiNonAccettatiException ex) {
            return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), Map.of(CAMPO_TERMINI, ex.getMessage()));
        }
    }
}
