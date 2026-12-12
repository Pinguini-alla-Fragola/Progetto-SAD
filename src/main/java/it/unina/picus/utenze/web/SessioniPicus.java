package it.unina.picus.utenze.web;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Apre e riallinea la sessione di chi si autentica fuori dai filtri di login di Spring Security, con lo stesso
 * {@link SecurityContextRepository} del login con password (bean di {@code SecurityConfig}).
 */
@Component
class SessioniPicus {

    private final SecurityContextRepository contesti;

    SessioniPicus(SecurityContextRepository contesti) {
        this.contesti = contesti;
    }

    /**
     * Chiude la sessione precedente e ne apre una nuova: nuovo identificativo e nuovo token CSRF, come dopo il login
     * con password. Più forte del solo cambio d'identificativo: nessun attributo della sessione anonima sopravvive.
     */
    void apri(Authentication autenticazione, HttpServletRequest richiesta, HttpServletResponse risposta) {
        HttpSession precedente = richiesta.getSession(false);
        if (precedente != null) {
            precedente.invalidate();
        }
        richiesta.getSession(true);
        salva(autenticazione, richiesta, risposta);
    }

    /** Sostituisce l'autenticazione della sessione corrente, per esempio dopo un aumento della versione. */
    void riallinea(Authentication autenticazione, HttpServletRequest richiesta, HttpServletResponse risposta) {
        salva(autenticazione, richiesta, risposta);
    }

    /**
     * Come i filtri di login di Spring Security, anche nel contesto della richiesta in corso: il registro delle
     * operazioni vi riconosce un accesso riuscito.
     */
    private void salva(Authentication autenticazione, HttpServletRequest richiesta, HttpServletResponse risposta) {
        SecurityContext contesto = SecurityContextHolder.createEmptyContext();
        contesto.setAuthentication(autenticazione);
        SecurityContextHolder.setContext(contesto);
        contesti.saveContext(contesto, richiesta, risposta);
    }
}
