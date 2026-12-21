package it.unina.picus.utenze.web;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import it.unina.picus.shared.ControlloSessione;
import it.unina.picus.shared.RichiestaApi;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * A ogni richiesta conferma che l'account della sessione esista ancora, sia attivo e abbia la stessa password
 * dell'accesso: una revoca o un cambio di password chiude la sessione alla richiesta successiva (302 al login per le pagine HTML, 401 per le API,
 * come in {@link RichiestaApi}). Il login dice solo che la sessione è terminata, con lo stesso testo per ogni causa,
 * così non rivela lo stato dell'account. Fa parte della catena di Spring Security, subito dopo il caricamento
 * della sessione e prima di CSRF e dei permessi di ruolo. Solo le due informative pubbliche di collaudo
 * restano consultabili come anonimo dopo la chiusura della sessione.
 *
 * <p>Una sessione dura al massimo {@code picus.utenze.sessione.durata-massima} dalla prima richiesta autenticata,
 * cioè dall'accesso, anche se resta sempre attiva: oltre, si chiude come una sessione revocata. L'accesso stesso
 * cambia l'identificativo della sessione (Spring Security, per il login da modulo e per quello JSON).</p>
 *
 * <p>Si chiude anche dopo il timeout di inattività della sessione ({@code server.servlet.session.timeout}) senza
 * richieste dell'utente. Il flusso degli aggiornamenti ({@code Accept: text/event-stream}) e le riletture che il
 * browser fa da solo dopo un segnale ({@value #LETTURA_AUTOMATICA}) tengono viva la sessione nel contenitore ma non
 * contano come attività: una pagina lasciata aperta non allunga la sessione (ADR-011).</p>
 *
 * <p>Gli asset statici sono pubblici e non mostrano dati dell'account: per loro la verifica, che legge l'account
 * dal database, non si esegue.</p>
 */
@Component
class VerificaSessioneFilter extends OncePerRequestFilter implements ControlloSessione {

    private static final PathPatternRequestMatcher.Builder PERCORSO = PathPatternRequestMatcher.withDefaults();
    private static final RequestMatcher ASSET_STATICI = new OrRequestMatcher(
            PERCORSO.matcher("/css/**"),
            PERCORSO.matcher("/js/**"),
            PERCORSO.matcher("/img/**"),
            PERCORSO.matcher("/fonts/**"),
            PERCORSO.matcher("/favicon.ico"));

    /** Attributo di sessione con l'istante, in millisecondi, della prima richiesta autenticata. */
    static final String INIZIO_SESSIONE = VerificaSessioneFilter.class.getName() + ".inizio";

    /** Attributo di sessione con l'istante, in millisecondi, dell'ultima richiesta che conta come attività. */
    static final String ULTIMA_ATTIVITA = VerificaSessioneFilter.class.getName() + ".ultimaAttivita";

    /** Intestazione delle riletture automatiche del browser, che non contano come attività dell'utente. */
    static final String LETTURA_AUTOMATICA = "X-Lettura-Automatica";

    private final AutenticazioneUtenze utenze;
    private final Clock clock;
    private final Duration durataMassima;
    private final InformativeAiuto informative;

    VerificaSessioneFilter(AutenticazioneUtenze utenze, Clock clock,
            @Value("${picus.utenze.sessione.durata-massima}") Duration durataMassima, InformativeAiuto informative) {
        this.utenze = utenze;
        this.clock = clock;
        this.durataMassima = durataMassima;
        this.informative = informative;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return assetStatico(request);
    }

    /** Asset statici pubblici, che non mostrano dati dell'account. */
    static boolean assetStatico(HttpServletRequest request) {
        return ASSET_STATICI.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof PrincipalePicus principale)) {
            chain.doFilter(request, response);
            return;
        }

        HttpSession sessione = request.getSession(false);
        if (sessione != null && scaduta(sessione)) {
            chiudiSessione(request, response, sessione, chain);
            return;
        }
        var corrente = utenze.verificaAccountSessione(principale.accountId(), principale.versioneCredenziali());
        if (corrente.isEmpty()) {
            chiudiSessione(request, response, sessione, chain);
            return;
        }
        var identita = corrente.orElseThrow();
        request.setAttribute(IdentitaResolver.ATTRIBUTO_IDENTITA, identita);
        // I matcher di sicurezza devono vedere il ruolo corrente prima del binding HTTP.
        var aggiornata = PrincipalePicus.autenticazione(identita, principale.versioneCredenziali(), auth.getDetails());
        SecurityContextHolder.getContext().setAuthentication(aggiornata);
        if (sessione != null) {
            annotaRichiesta(sessione, request);
        }
        chain.doFilter(request, response);
    }

    /**
     * {@inheritDoc}
     *
     * <p>La durata massima si conta dalla prima richiesta autenticata, che segue subito l'accesso; l'inattività
     * dall'ultima richiesta dell'utente. Senza questi istanti, cioè prima della prima richiesta, la sessione è
     * valida.</p>
     */
    @Override
    public boolean scaduta(HttpSession sessione) {
        long ora = clock.millis();
        try {
            return oltre(sessione, INIZIO_SESSIONE, ora, durataMassima.toMillis())
                    || oltre(sessione, ULTIMA_ATTIVITA, ora, inattivitaMassima(sessione));
        } catch (IllegalStateException invalidata) {
            return true;
        }
    }

    private static boolean oltre(HttpSession sessione, String attributo, long ora, long limite) {
        return limite > 0 && sessione.getAttribute(attributo) instanceof Long istante && ora - istante > limite;
    }

    /** Il timeout del contenitore, in millisecondi; zero o meno vuol dire senza limite. */
    private static long inattivitaMassima(HttpSession sessione) {
        return sessione.getMaxInactiveInterval() * 1000L;
    }

    /** Fissa l'inizio alla prima richiesta e l'ultima attività a ogni richiesta dell'utente. */
    private void annotaRichiesta(HttpSession sessione, HttpServletRequest request) {
        long ora = clock.millis();
        if (sessione.getAttribute(INIZIO_SESSIONE) == null) {
            sessione.setAttribute(INIZIO_SESSIONE, ora);
        }
        if (attivitaDellUtente(request) || sessione.getAttribute(ULTIMA_ATTIVITA) == null) {
            sessione.setAttribute(ULTIMA_ATTIVITA, ora);
        }
    }

    /**
     * Un nuovo accesso sulla stessa sessione fa ripartire durata massima e inattività: li fissa la prossima richiesta.
     */
    static void ricomincia(HttpServletRequest request) {
        HttpSession sessione = request.getSession(false);
        if (sessione != null) {
            sessione.removeAttribute(INIZIO_SESSIONE);
            sessione.removeAttribute(ULTIMA_ATTIVITA);
        }
    }

    /**
     * Vero per le richieste dell'utente; falso per il flusso degli aggiornamenti e le riletture automatiche, che non
     * allungano la sessione né ripristinano l'accesso dal dispositivo ({@link RestaConnessoFilter}).
     */
    static boolean attivitaDellUtente(HttpServletRequest request) {
        String accetta = request.getHeader(HttpHeaders.ACCEPT);
        return request.getHeader(LETTURA_AUTOMATICA) == null
                && (accetta == null || !accetta.contains(MediaType.TEXT_EVENT_STREAM_VALUE));
    }

    private void chiudiSessione(HttpServletRequest request, HttpServletResponse response, HttpSession sessione,
            FilterChain chain) throws IOException, ServletException {
        SecurityContextHolder.clearContext();
        if (sessione != null) {
            sessione.invalidate();
        }
        if (informative.matches(request)) {
            chain.doFilter(request, response);
        } else if (RichiestaApi.chiedeJson(request)) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED); // API: 401, nessun redirect
        } else {
            response.sendRedirect(request.getContextPath() + "/login?sessione");
        }
    }
}
