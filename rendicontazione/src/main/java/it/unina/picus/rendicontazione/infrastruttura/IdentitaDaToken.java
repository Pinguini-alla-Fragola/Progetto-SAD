package it.unina.picus.rendicontazione.infrastruttura;

import java.util.UUID;

import org.springframework.core.MethodParameter;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;
import it.unina.picus.rendicontazione.comune.Ruolo;

/**
 * Passa ai controller l'utente dichiarato da PICUS nel token già verificato: un parametro
 * {@link IdentitaAutenticata} riceve account ({@code sub}) e ruolo ({@code ruolo}).
 */
public class IdentitaDaToken implements HandlerMethodArgumentResolver {

    /**
     * Identità contenuta in un token verificato.
     *
     * @param token token utente
     * @return account e ruolo
     */
    public static IdentitaAutenticata da(Jwt token) {
        return new IdentitaAutenticata(UUID.fromString(token.getSubject()),
            Ruolo.valueOf(token.getClaimAsString(DecodificaTokenUtente.CLAIM_RUOLO)));
    }

    @Override
    public boolean supportsParameter(MethodParameter parametro) {
        return IdentitaAutenticata.class.equals(parametro.getParameterType());
    }

    @Override
    public IdentitaAutenticata resolveArgument(MethodParameter parametro, ModelAndViewContainer modello,
                                               NativeWebRequest richiesta, WebDataBinderFactory fabbrica) {
        Authentication autenticazione = SecurityContextHolder.getContext().getAuthentication();
        if (autenticazione instanceof JwtAuthenticationToken token) {
            return da(token.getToken());
        }
        throw new AuthenticationCredentialsNotFoundException("Richiesta senza token utente");
    }
}
