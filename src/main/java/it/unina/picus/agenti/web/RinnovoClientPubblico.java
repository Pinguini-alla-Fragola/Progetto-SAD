package it.unina.picus.agenti.web;

import java.util.HashMap;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.web.authentication.AuthenticationConverter;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Riconosce un client pubblico che rinnova o revoca i propri token: il server di autorizzazione di Spring Security
 * autentica i client pubblici solo nello scambio del codice con PKCE. Qui basta il {@code client_id}: il token di rinnovo
 * è legato al client e cambia a ogni uso. Solo il riuso del token immediatamente precedente provoca
 * la revoca automatica del collegamento. I token più vecchi sono rifiutati.
 */
final class RinnovoClientPubblico {

    private static final String PARAMETRO_USO = RinnovoClientPubblico.class.getName() + ".uso";
    private static final String USO_RINNOVO = "rinnovo";
    private static final String USO_REVOCA = "revoca";

    private RinnovoClientPubblico() {
    }

    /** Riconosce il client senza segreto solo sui percorsi di rinnovo e revoca configurati dal server. */
    static final class Convertitore implements AuthenticationConverter {

        private final AuthorizationServerSettings percorsi;

        Convertitore(AuthorizationServerSettings percorsi) {
            this.percorsi = percorsi;
        }

        @Override
        public Authentication convert(HttpServletRequest richiesta) {
            String percorso = richiesta.getRequestURI().substring(richiesta.getContextPath().length());
            boolean rinnovo = percorsi.getTokenEndpoint().equals(percorso)
                    && AuthorizationGrantType.REFRESH_TOKEN.getValue()
                            .equals(richiesta.getParameter(OAuth2ParameterNames.GRANT_TYPE));
            boolean revocaToken = percorsi.getTokenRevocationEndpoint().equals(percorso)
                    && richiesta.getParameter(OAuth2ParameterNames.TOKEN) != null;
            if (!rinnovo && !revocaToken) {
                return null;
            }
            String clientId = richiesta.getParameter(OAuth2ParameterNames.CLIENT_ID);
            if (clientId == null || clientId.isBlank() || richiesta.getHeader(HttpHeaders.AUTHORIZATION) != null
                    || richiesta.getParameter(OAuth2ParameterNames.CLIENT_SECRET) != null
                    || richiesta.getParameter(OAuth2ParameterNames.CLIENT_ASSERTION) != null) {
                return null;
            }
            if (richiesta.getParameterValues(OAuth2ParameterNames.CLIENT_ID).length != 1) {
                throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_REQUEST);
            }
            Map<String, Object> parametri = new HashMap<>();
            parametri.put(PARAMETRO_USO, rinnovo ? USO_RINNOVO : USO_REVOCA);
            return new OAuth2ClientAuthenticationToken(clientId, ClientAuthenticationMethod.NONE, null, parametri);
        }
    }

    /** Autentica il client pubblico di un rinnovo, se è ancora ammesso e senza segreto. */
    static final class Verifica implements AuthenticationProvider {

        private final RegisteredClientRepository client;

        Verifica(RegisteredClientRepository client) {
            this.client = client;
        }

        @Override
        public Authentication authenticate(Authentication autenticazione) {
            OAuth2ClientAuthenticationToken richiesta = (OAuth2ClientAuthenticationToken) autenticazione;
            if (!ClientAuthenticationMethod.NONE.equals(richiesta.getClientAuthenticationMethod())
                    || richiesta.getAdditionalParameters().get(PARAMETRO_USO) == null) {
                return null;
            }
            RegisteredClient registrato = client.findByClientId(richiesta.getPrincipal().toString());
            if (registrato == null
                    || !registrato.getClientAuthenticationMethods().contains(ClientAuthenticationMethod.NONE)) {
                throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_CLIENT);
            }
            return new OAuth2ClientAuthenticationToken(registrato, ClientAuthenticationMethod.NONE, null);
        }

        @Override
        public boolean supports(Class<?> tipo) {
            return OAuth2ClientAuthenticationToken.class.isAssignableFrom(tipo);
        }
    }
}
