package it.unina.picus.utenze.web;

import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.savedrequest.DefaultSavedRequest;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.utenze.interno.applicazione.AccessoPasskey;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze.AccessoVerificato;
import it.unina.picus.utenze.interno.applicazione.SfidaPasskey;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Accesso con passkey, senza sessione: {@code POST /api/auth/passkey/opzioni} avvia la sfida,
 * {@code POST /api/auth/passkey/accesso} la conclude e apre la sessione, come il login con password.
 *
 * <p>La sfida resta nella sessione HTTP e si usa una volta sola (vedi {@link SfidaInSessione}). Alla conclusione
 * la sessione precedente viene chiusa e se ne apre una nuova (nuovo identificativo e nuovo token CSRF, come dopo
 * il login con password): il client deve rileggere {@code /api/auth/csrf}. Il ruolo viene dall'account nel
 * database, mai dal client.</p>
 *
 * <p>Se l'accesso era partito da una pagina protetta, per esempio il link di un avviso email, la risposta è
 * {@code 200} con {@code {"destinazione": "/percorso?query"}}: la pagina che Spring Security aveva salvato nella
 * sessione che si chiude, come fa il login con password. Altrimenti la risposta è {@code 204}.</p>
 */
@RestController
@RequestMapping("/api/auth/passkey")
class AccessoPasskeyController {

    static final String ATTRIBUTO_SFIDA = AccessoPasskeyController.class.getName() + ".sfida";

    /** Percorso della stessa origine: inizia con una sola barra e non contiene barre rovesciate né spazi. */
    private static final Pattern PERCORSO_INTERNO = Pattern.compile("/(?![/\\\\])[^\\\\\\s]*");

    private final AccessoPasskey accesso;
    private final SecurityContextRepository contesti = new HttpSessionSecurityContextRepository();
    private final RequestCache pagineRichieste = new HttpSessionRequestCache();

    AccessoPasskeyController(AccessoPasskey accesso) {
        this.accesso = accesso;
    }

    @PostMapping(value = "/opzioni", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> opzioni(HttpServletRequest richiesta) {
        SfidaPasskey sfida = accesso.avviaAccesso();
        SfidaInSessione.conserva(richiesta, ATTRIBUTO_SFIDA, sfida);
        return ResponseEntity.ok(sfida.opzioni());
    }

    @PostMapping("/accesso")
    ResponseEntity<Destinazione> accedi(@RequestBody RispostaPasskeyJson corpo, HttpServletRequest richiesta,
            HttpServletResponse risposta) {
        SfidaPasskey sfida = SfidaInSessione.preleva(richiesta, ATTRIBUTO_SFIDA);
        AccessoVerificato verificato = accesso.concludiAccesso(sfida, corpo.testo());
        // Va letta prima di chiudere la sessione che la contiene.
        Optional<String> pagina = paginaRichiesta(richiesta, risposta);
        apriSessione(verificato, richiesta, risposta);
        return pagina.map(percorso -> ResponseEntity.ok(new Destinazione(percorso)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** Pagina da riaprire dopo l'accesso. */
    record Destinazione(String destinazione) {}

    private Optional<String> paginaRichiesta(HttpServletRequest richiesta, HttpServletResponse risposta) {
        if (pagineRichieste.getRequest(richiesta, risposta) instanceof DefaultSavedRequest salvata
                && "GET".equals(salvata.getMethod())) {
            return paginaInterna(salvata.getRequestURI(), salvata.getQueryString());
        }
        return Optional.empty();
    }

    /** Percorso e query di una pagina di PICUS; vuoto per tutto ciò che il browser potrebbe aprire altrove. */
    static Optional<String> paginaInterna(String percorso, String query) {
        if (percorso == null || !PERCORSO_INTERNO.matcher(percorso).matches()) {
            return Optional.empty();
        }
        return Optional.of(query == null || query.isEmpty() ? percorso : percorso + "?" + query);
    }

    private void apriSessione(AccessoVerificato verificato, HttpServletRequest richiesta,
            HttpServletResponse risposta) {
        HttpSession precedente = richiesta.getSession(false);
        if (precedente != null) {
            precedente.invalidate();
        }
        richiesta.getSession(true);
        Authentication autenticazione = PrincipalePicus.autenticazione(verificato.identita(),
                verificato.versioneCredenziali(), new WebAuthenticationDetailsSource().buildDetails(richiesta));
        SecurityContext contesto = new SecurityContextImpl(autenticazione);
        // Come i filtri di login di Spring Security, anche nel contesto della richiesta in corso: il registro delle
        // operazioni vi riconosce un accesso riuscito.
        SecurityContextHolder.setContext(contesto);
        contesti.saveContext(contesto, richiesta, risposta);
    }
}
