package it.unina.picus.rendicontazioneremota.web;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.RegoleHttpModulo;

/**
 * La sonda della rendicontazione si legge senza accesso, come {@code /actuator/health}: la interroga la pagina di
 * stato dalla rete interna e risponde solo con uno stato, senza dettagli. Le API inoltrate seguono le regole del
 * monitoraggio.
 */
@Component
class RegoleHttpRendicontazioneRemota implements RegoleHttpModulo {

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        regole.requestMatchers(HttpMethod.GET, SondaRendicontazione.PERCORSO).permitAll();
    }
}
