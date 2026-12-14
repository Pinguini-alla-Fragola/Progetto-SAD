package it.unina.picus.agenti.web;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationValidator;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.web.authentication.AuthenticationConverter;

import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.DocumentoClient;

/**
 * Regole delle richieste di autorizzazione degli assistenti, oltre a quelle di Spring Security: l'indirizzo di ritorno
 * di un'app sul computer ({@code http://localhost} o {@code 127.0.0.1}) può cambiare porta, il parametro
 * {@code resource} (RFC 8707) deve indicare l'endpoint MCP di PICUS, e una richiesta senza ambiti chiede la sola lettura.
 */
final class RichiesteAutorizzazioneAssistenti {

    private static final String RESOURCE = "resource";
    private static final String ERRORE_RFC6749 = "https://datatracker.ietf.org/doc/html/rfc6749#section-4.1.2.1";

    private RichiesteAutorizzazioneAssistenti() {
    }

    /**
     * Controlli della richiesta di autorizzazione: indirizzo di ritorno, ambiti e risorsa.
     *
     * @param indirizzi indirizzi pubblici di PICUS
     * @return validatore da dare al provider delle richieste di autorizzazione
     */
    static Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> validatore(IndirizziAssistenti indirizzi) {
        Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> redirect =
                RichiesteAutorizzazioneAssistenti::controllaRedirect;
        return redirect.andThen(OAuth2AuthorizationCodeRequestAuthenticationValidator.DEFAULT_SCOPE_VALIDATOR)
                .andThen(contesto -> controllaRisorsa(contesto, indirizzi));
    }

    /**
     * Converte la richiesta come Spring Security e, se il client non chiede ambiti, chiede la lettura.
     *
     * @param originale convertitore di Spring Security
     * @return convertitore con l'ambito predefinito
     */
    static AuthenticationConverter conLetturaPredefinita(AuthenticationConverter originale) {
        return richiesta -> {
            Authentication convertita = originale.convert(richiesta);
            if (convertita instanceof OAuth2AuthorizationCodeRequestAuthenticationToken token
                    && token.getScopes().isEmpty()) {
                return new OAuth2AuthorizationCodeRequestAuthenticationToken(token.getAuthorizationUri(),
                        token.getClientId(), (Authentication) token.getPrincipal(), token.getRedirectUri(),
                        token.getState(), Set.of(Ambito.LETTURA.valore()), token.getAdditionalParameters());
            }
            return convertita;
        };
    }

    private static void controllaRedirect(OAuth2AuthorizationCodeRequestAuthenticationContext contesto) {
        OAuth2AuthorizationCodeRequestAuthenticationToken richiesta = contesto.getAuthentication();
        RegisteredClient client = contesto.getRegisteredClient();
        String redirect = richiesta.getRedirectUri();
        boolean valido = redirect == null ? client.getRedirectUris().size() == 1
                : DocumentoClient.corrisponde(client.getRedirectUris(), redirect);
        if (!valido) {
            // Nessun ritorno verso un indirizzo non registrato: l'errore resta nella pagina di PICUS.
            throw errore(OAuth2ErrorCodes.INVALID_REQUEST, OAuth2ParameterNames.REDIRECT_URI, richiesta, null);
        }
    }

    private static void controllaRisorsa(OAuth2AuthorizationCodeRequestAuthenticationContext contesto,
            IndirizziAssistenti indirizzi) {
        OAuth2AuthorizationCodeRequestAuthenticationToken richiesta = contesto.getAuthentication();
        Object risorsa = richiesta.getAdditionalParameters().get(RESOURCE);
        if (risorsa == null) {
            return;
        }
        List<?> valori = risorsa instanceof String[] elenco ? List.of(elenco) : List.of(risorsa);
        if (valori.size() != 1 || !indirizzi.risorsa().equals(senzaBarraFinale(String.valueOf(valori.get(0))))) {
            String ritorno = richiesta.getRedirectUri() != null ? richiesta.getRedirectUri()
                    : contesto.getRegisteredClient().getRedirectUris().iterator().next();
            throw errore("invalid_target", RESOURCE, richiesta, ritorno);
        }
    }

    private static String senzaBarraFinale(String valore) {
        return valore.endsWith("/") ? valore.substring(0, valore.length() - 1) : valore;
    }

    private static OAuth2AuthorizationCodeRequestAuthenticationException errore(String codice, String parametro,
            OAuth2AuthorizationCodeRequestAuthenticationToken richiesta, String ritorno) {
        OAuth2Error errore = new OAuth2Error(codice, "OAuth 2.0 Parameter: " + parametro, ERRORE_RFC6749);
        OAuth2AuthorizationCodeRequestAuthenticationToken risultato = new OAuth2AuthorizationCodeRequestAuthenticationToken(
                richiesta.getAuthorizationUri(), richiesta.getClientId(), (Authentication) richiesta.getPrincipal(),
                ritorno, richiesta.getState(), richiesta.getScopes(), richiesta.getAdditionalParameters());
        risultato.setAuthenticated(true);
        return new OAuth2AuthorizationCodeRequestAuthenticationException(errore, risultato);
    }
}
