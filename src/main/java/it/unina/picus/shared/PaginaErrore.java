package it.unina.picus.shared;

import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.webmvc.autoconfigure.error.ErrorViewResolver;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.WebAttributes;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.ModelAndView;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Pagina di errore HTML di PICUS al posto di quella predefinita di Spring Boot (Whitelabel): ogni errore usa la
 * vista {@value #VISTA}, con il modello di Spring Boot più il {@value #MOTIVO} che sceglie la spiegazione da mostrare.
 * Un 403 nato dal controllo CSRF è una pagina rimasta aperta troppo a lungo, non un ruolo sbagliato. Le API non
 * arrivano qui: ricevono il proprio errore JSON.
 */
@Component
class PaginaErrore implements ErrorViewResolver {

    /** Vista {@code templates/error.html}, che Spring Boot userebbe anche senza questa classe. */
    static final String VISTA = "error";

    /** Attributo del modello con il motivo: permesso, negato, sessione, assente, richiesta, servizio o interno. */
    static final String MOTIVO = "motivo";

    /** Motivo di un diniego deciso dalle regole dei moduli, per ruolo o per legame con la risorsa. */
    static final String MOTIVO_NEGATO = "negato";

    /**
     * Attributo del modello con lo stato HTTP della risposta. Quello di Spring Boot ({@code status}) vale 999 quando
     * qualcuno apre {@code /error} direttamente, che invece risponde 500.
     */
    static final String CODICE = "codice";

    @Override
    public ModelAndView resolveErrorView(HttpServletRequest richiesta, HttpStatus stato, Map<String, Object> modello) {
        Map<String, Object> pagina = new HashMap<>(modello);
        pagina.put(MOTIVO, motivoPer(richiesta, stato));
        pagina.put(CODICE, stato.value());
        return new ModelAndView(VISTA, pagina, stato);
    }

    /**
     * Pagina per un {@link AccessoNegatoException} su una pagina HTML: un {@code 403} che dice che l'accesso non è
     * consentito, senza il messaggio dell'eccezione né dati della risorsa.
     */
    static ModelAndView accessoNegato() {
        HttpStatus stato = HttpStatus.FORBIDDEN;
        return new ModelAndView(VISTA, Map.of(MOTIVO, MOTIVO_NEGATO, CODICE, stato.value()), stato);
    }

    static String motivoPer(HttpServletRequest richiesta, HttpStatus stato) {
        return switch (stato) {
            case FORBIDDEN -> richiesta.getAttribute(WebAttributes.ACCESS_DENIED_403) instanceof CsrfException
                    ? "sessione"
                    : "permesso";
            case NOT_FOUND -> "assente";
            case SERVICE_UNAVAILABLE -> "servizio";
            default -> stato.is5xxServerError() ? "interno" : "richiesta";
        };
    }
}
