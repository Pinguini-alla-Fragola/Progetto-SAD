package it.unina.picus.aggiornamenti.web;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.DispatcherTypeRequestMatcher;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.RegoleHttpModulo;

import jakarta.servlet.DispatcherType;

/**
 * Il flusso si apre con una sessione autenticata di qualunque ruolo. La sua chiusura passa da un dispatch
 * {@code ASYNC} della stessa richiesta, già autorizzata all'apertura: va lasciato passare anche se nel frattempo la
 * sessione è finita, altrimenti la sicurezza proverebbe a scrivere un 401 su una risposta già inviata.
 */
@Component
class RegoleHttpAggiornamenti implements RegoleHttpModulo {

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        var flusso = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, EventiController.PERCORSO);
        regole.requestMatchers(new AndRequestMatcher(new DispatcherTypeRequestMatcher(DispatcherType.ASYNC), flusso))
                .permitAll()
                .requestMatchers(flusso).authenticated();
    }
}
