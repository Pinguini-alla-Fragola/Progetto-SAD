package it.unina.picus.comunicazioni.web;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.RegoleHttpModulo;

/**
 * Ruoli richiesti dai percorsi delle comunicazioni: invio e riscontri del Banco, ricevute di OPT e Operatori, centro
 * notifiche di ogni account.
 */
@Component
class RegoleHttpComunicazioni implements RegoleHttpModulo {

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        // Il ruolo si controlla prima di leggere il modulo, allegati compresi.
        regole.requestMatchers(HttpMethod.POST, "/api/comunicazioni").hasRole("BANCO")
                .requestMatchers(HttpMethod.GET, "/api/comunicazioni/inviate",
                        "/api/comunicazioni/destinatari",
                        "/api/comunicazioni/*/riscontri").hasRole("BANCO")
                .requestMatchers(HttpMethod.GET, "/api/comunicazioni/ricevute").hasAnyRole("OPT", "OPERATORE")
                .requestMatchers("/api/comunicazioni/*/avvisi-email/**").hasRole("BANCO")
                .requestMatchers("/api/notifiche", "/api/notifiche/**").hasAnyRole("BANCO", "OPT", "OPERATORE");
    }
}
