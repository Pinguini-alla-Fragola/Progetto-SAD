package it.unina.picus.catalogo.web;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.RegoleHttpModulo;

/** Ruoli richiesti dai percorsi del catalogo: offerte delle OPT e gestione delle misure del Banco. */
@Component
class RegoleHttpCatalogo implements RegoleHttpModulo {

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        regole.requestMatchers(HttpMethod.GET, "/api/catalogo/offerte-opt/*").hasAnyRole("OPT", "BANCO")
                .requestMatchers(HttpMethod.HEAD, "/api/catalogo/offerte-opt/*").hasAnyRole("OPT", "BANCO")
                .requestMatchers("/api/catalogo/offerte-opt/misure/*").hasRole("OPT")
                .requestMatchers(HttpMethod.GET, "/api/catalogo/offerte-opt/*/fasce",
                        "/api/catalogo/offerte-opt/*/occorrenze").hasAnyRole("OPT", "BANCO")
                .requestMatchers("/api/catalogo/offerte-opt/misure/*/fasce",
                        "/api/catalogo/offerte-opt/misure/*/fasce/*").hasRole("OPT")
                .requestMatchers(HttpMethod.GET, "/api/catalogo/misure/tutte").hasRole("BANCO")
                .requestMatchers(HttpMethod.POST, "/api/catalogo/misure",
                        "/api/catalogo/misure/*/disattivazione").hasRole("BANCO")
                .requestMatchers(HttpMethod.PUT, "/api/catalogo/misure/*").hasRole("BANCO")
                // letture del catalogo: ogni account autenticato, con la sessione già verificata dal filtro
                .requestMatchers(HttpMethod.GET, "/api/catalogo/misure", "/api/catalogo/misure/*",
                        "/api/catalogo/comuni").authenticated();
    }
}
