package it.unina.picus.agenti.web;

import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;

/**
 * Consensi mai ricordati: ogni nuovo collegamento passa dalla pagina del consenso, che mostra client, permessi e lo stato
 * dell'interruttore del Banco. Il consenso dato vive nel collegamento finché l'account non lo scollega.
 */
final class ConsensiNonRicordati implements OAuth2AuthorizationConsentService {

    @Override
    public void save(OAuth2AuthorizationConsent consenso) {
        // Niente da ricordare: il prossimo collegamento chiederà di nuovo il consenso.
    }

    @Override
    public void remove(OAuth2AuthorizationConsent consenso) {
        // Niente da togliere.
    }

    @Override
    public OAuth2AuthorizationConsent findById(String registeredClientId, String principalName) {
        return null;
    }
}
