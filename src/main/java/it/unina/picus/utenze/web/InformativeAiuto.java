package it.unina.picus.utenze.web;

import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;

/** Unica regola per mostrare e aprire i due testi di collaudo, anche senza una sessione valida. */
@Component
class InformativeAiuto implements RequestMatcher {

    private static final PathPatternRequestMatcher.Builder PERCORSO = PathPatternRequestMatcher.withDefaults();
    private static final RequestMatcher LETTURA = new OrRequestMatcher(
            PERCORSO.matcher(HttpMethod.GET, "/aiuto/cookie-policy"),
            PERCORSO.matcher(HttpMethod.GET, "/aiuto/privacy-policy"));

    private final boolean disponibili;

    InformativeAiuto(Environment ambiente) {
        disponibili = ambiente.matchesProfiles("demo");
    }

    boolean disponibili() {
        return disponibili;
    }

    @Override
    public boolean matches(HttpServletRequest richiesta) {
        return disponibili && LETTURA.matches(richiesta);
    }
}
