package it.unina.picus.utenze.web;

import java.io.IOException;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.OrigineRichiesta;
import it.unina.picus.shared.RichiestaApi;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Limite per indirizzo IP sulle richieste senza sessione che costano al server: login (verifica BCrypt), richiesta
 * del link di recupero, verifica e uso dei link di recupero e di attivazione, nuovo link di attivazione.
 *
 * <p>Completa i limiti per email e per link: chi prova molte email diverse, o molti link inventati, dallo stesso
 * indirizzo viene fermato qui, prima di Spring Security e quindi prima di ogni verifica della password. Oltre la
 * soglia l'API risponde {@code 429} con {@code Retry-After} e il corpo comune degli errori ({@link ErroreApi}), il
 * login da modulo torna alla pagina di accesso con l'avviso di attesa. Dietro un reverse proxy l'indirizzo è quello del client solo se il proxy è configurato
 * ({@code PICUS_FORWARD_HEADERS}); altrimenti tutte le richieste risultano dal proxy.</p>
 *
 * <p>È registrato come filtro servlet da {@code ConfigurazioneLimitatori}, subito prima della catena di sicurezza.</p>
 */
class LimitatoreIngressiFilter extends OncePerRequestFilter {

    static final String MESSAGGIO_TROPPE_RICHIESTE =
            "Troppe richieste da questo indirizzo. Riprova tra qualche minuto.";
    static final Duration FINESTRA = Duration.ofMinutes(5);
    private static final String RIPROVA_DOPO_SECONDI = Long.toString(FINESTRA.toSeconds());

    private static final PathPatternRequestMatcher.Builder PERCORSO = PathPatternRequestMatcher.withDefaults();
    private static final RequestMatcher LIMITATE = new OrRequestMatcher(
            PERCORSO.matcher(HttpMethod.POST, "/login"),
            PERCORSO.matcher(HttpMethod.POST, "/api/auth/login"),
            PERCORSO.matcher(HttpMethod.POST, "/api/auth/recupera"),
            PERCORSO.matcher(HttpMethod.POST, "/api/auth/recupera/**"),
            PERCORSO.matcher(HttpMethod.POST, "/api/auth/attiva/**"),
            PERCORSO.matcher(HttpMethod.POST, "/api/auth/passkey/**"));

    private final LimitatoreRichieste limitatore;
    private final JsonMapper json;

    LimitatoreIngressiFilter(LimitatoreRichieste limitatore, JsonMapper json) {
        this.limitatore = limitatore;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !LIMITATE.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (limitatore.ammetti(OrigineRichiesta.di(request.getRemoteAddr())).isPresent()) {
            chain.doFilter(request, response);
            return;
        }
        if (!RichiestaApi.chiedeJson(request)) {
            response.sendRedirect(request.getContextPath() + "/login?attesa");
            return;
        }
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, RIPROVA_DOPO_SECONDI);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), ErroreApi.risposta(HttpStatus.TOO_MANY_REQUESTS,
                MESSAGGIO_TROPPE_RICHIESTE).getBody());
    }
}
