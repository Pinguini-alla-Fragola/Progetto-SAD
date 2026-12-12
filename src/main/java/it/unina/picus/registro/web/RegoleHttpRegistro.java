package it.unina.picus.registro.web;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.AccessiImpostazioniBanco;
import it.unina.picus.shared.RegoleHttpModulo;

/** Il registro delle operazioni, con indirizzi IP e account, si legge solo dal Banco con le impostazioni sbloccate. */
@Component
class RegoleHttpRegistro implements RegoleHttpModulo {

    private final AccessiImpostazioniBanco impostazioni;

    RegoleHttpRegistro(AccessiImpostazioniBanco impostazioni) {
        this.impostazioni = impostazioni;
    }

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        regole.requestMatchers("/api/registro/**").access(impostazioni.soloBancoSbloccato());
    }
}
