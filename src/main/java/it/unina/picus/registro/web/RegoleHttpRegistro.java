package it.unina.picus.registro.web;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.RegoleHttpModulo;

/** Il registro delle operazioni si legge solo dal Banco, e solo con le impostazioni sbloccate (SecurityConfig). */
@Component
class RegoleHttpRegistro implements RegoleHttpModulo {

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        regole.requestMatchers("/api/registro/**").hasRole("BANCO");
    }
}
