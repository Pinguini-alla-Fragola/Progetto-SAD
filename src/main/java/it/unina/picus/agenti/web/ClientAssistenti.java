package it.unina.picus.agenti.web;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;

import it.unina.picus.agenti.interno.applicazione.ServizioClientAssistenti;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.DocumentoClient;

/**
 * Client degli assistenti per il server di autorizzazione: nessuna registrazione salvata, ogni client si riconosce dal
 * documento al suo {@code client_id}, se il dominio è ammesso dal Banco. Sono tutti client pubblici con PKCE e consenso
 * esplicito; il token di accesso dura poco, quello di rinnovo cambia a ogni uso.
 */
final class ClientAssistenti implements RegisteredClientRepository {

    private static final String PREFISSO_ID = "cimd:";

    private final ServizioClientAssistenti client;
    private final Duration durataAccesso;
    private final Duration durataRinnovo;

    ClientAssistenti(ServizioClientAssistenti client, Duration durataAccesso, Duration durataRinnovo) {
        this.client = client;
        this.durataAccesso = durataAccesso;
        this.durataRinnovo = durataRinnovo;
    }

    @Override
    public void save(RegisteredClient registeredClient) {
        throw new UnsupportedOperationException("I client degli assistenti non si registrano: pubblicano un documento");
    }

    @Override
    public RegisteredClient findById(String id) {
        if (id == null || !id.startsWith(PREFISSO_ID)) {
            return null;
        }
        try {
            String clientId = new String(Base64.getUrlDecoder().decode(id.substring(PREFISSO_ID.length())),
                    StandardCharsets.UTF_8);
            return findByClientId(clientId);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Override
    public RegisteredClient findByClientId(String clientId) {
        return client.client(clientId).map(this::registrato).orElse(null);
    }

    private RegisteredClient registrato(DocumentoClient documento) {
        String clientId = documento.clientId().toString();
        return RegisteredClient.withId(PREFISSO_ID + Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(clientId.getBytes(StandardCharsets.UTF_8)))
                .clientId(clientId)
                .clientName(documento.nome())
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .redirectUris(indirizzi -> indirizzi.addAll(documento.redirectUris()))
                .scope(Ambito.LETTURA.valore())
                .scope(Ambito.AZIONI.valore())
                .clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(true)
                        .build())
                .tokenSettings(TokenSettings.builder()
                        .accessTokenFormat(OAuth2TokenFormat.SELF_CONTAINED)
                        .accessTokenTimeToLive(durataAccesso)
                        .refreshTokenTimeToLive(durataRinnovo)
                        .reuseRefreshTokens(false)
                        .authorizationCodeTimeToLive(Duration.ofMinutes(2))
                        .build())
                .build();
    }
}
