package it.unina.picus.utenze.web;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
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
 * <p>La sfida resta nella sessione HTTP e si usa una volta sola. Alla conclusione la sessione precedente viene
 * chiusa e se ne apre una nuova (nuovo identificativo e nuovo token CSRF, come dopo il login con password): il
 * client deve rileggere {@code /api/auth/csrf}. Il ruolo viene dall'account nel database, mai dal client.</p>
 */
@RestController
@RequestMapping("/api/auth/passkey")
class AccessoPasskeyController {

    static final String ATTRIBUTO_SFIDA = AccessoPasskeyController.class.getName() + ".sfida";

    private final AccessoPasskey accesso;
    private final SecurityContextRepository contesti = new HttpSessionSecurityContextRepository();

    AccessoPasskeyController(AccessoPasskey accesso) {
        this.accesso = accesso;
    }

    @PostMapping(value = "/opzioni", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> opzioni(HttpServletRequest richiesta) {
        SfidaPasskey sfida = accesso.avviaAccesso();
        richiesta.getSession().setAttribute(ATTRIBUTO_SFIDA, sfida);
        return ResponseEntity.ok(sfida.opzioni());
    }

    @PostMapping("/accesso")
    ResponseEntity<Void> accedi(@RequestBody RispostaPasskeyJson corpo, HttpServletRequest richiesta,
            HttpServletResponse risposta) {
        SfidaPasskey sfida = prelevaSfida(richiesta);
        AccessoVerificato verificato = accesso.concludiAccesso(sfida, corpo.testo());
        apriSessione(verificato, richiesta, risposta);
        return ResponseEntity.noContent().build();
    }

    /** La sfida si usa una sola volta, anche se la verifica fallisce. */
    private static SfidaPasskey prelevaSfida(HttpServletRequest richiesta) {
        HttpSession sessione = richiesta.getSession(false);
        if (sessione == null) {
            return null;
        }
        Object sfida = sessione.getAttribute(ATTRIBUTO_SFIDA);
        sessione.removeAttribute(ATTRIBUTO_SFIDA);
        return sfida instanceof SfidaPasskey valida ? valida : null;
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
        contesti.saveContext(contesto, richiesta, risposta);
    }
}
