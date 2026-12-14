package it.unina.picus.agenti.web;

import java.io.IOException;

import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Prima della protezione CSRF: una chiamata a {@code /mcp} senza token Bearer, o con un token scritto male, riceve
 * subito {@code 401} con l'indirizzo dei metadati, da cui l'assistente scopre come collegarsi. Le chiamate con il token,
 * che un altro sito non può allegare, il server delle risorse le esclude già dalla protezione CSRF; la sessione del
 * browser su questa catena non autentica nessuno.
 */
final class ChiamateConToken extends OncePerRequestFilter {

    private final RequestMatcher endpoint;
    private final AuthenticationEntryPoint nonAutenticato;
    private final BearerTokenResolver token = new DefaultBearerTokenResolver();

    ChiamateConToken(RequestMatcher endpoint, AuthenticationEntryPoint nonAutenticato) {
        this.endpoint = endpoint;
        this.nonAutenticato = nonAutenticato;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest richiesta) {
        return !endpoint.matches(richiesta);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest richiesta, HttpServletResponse risposta, FilterChain catena)
            throws ServletException, IOException {
        String letto;
        try {
            letto = token.resolve(richiesta);
        } catch (OAuth2AuthenticationException e) {
            nonAutenticato.commence(richiesta, risposta, e);
            return;
        }
        if (letto == null) {
            nonAutenticato.commence(richiesta, risposta,
                    new InsufficientAuthenticationException("Serve il token di un assistente collegato."));
            return;
        }
        catena.doFilter(richiesta, risposta);
    }
}
