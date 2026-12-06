package it.unina.picus.richieste.web;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.RegoleHttpModulo;

/** Ruoli dei percorsi di richieste: invio della OPT, coordinamento e privacy del Banco, risposte ai contatti. */
@Component
class RegoleHttpRichieste implements RegoleHttpModulo {

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        regole.requestMatchers(HttpMethod.POST, "/api/richieste").hasRole("OPT")
                .requestMatchers(HttpMethod.GET, "/api/richieste/mie", "/api/richieste/modulo").hasRole("OPT")
                .requestMatchers("/api/richieste/privacy").hasRole("BANCO")
                .requestMatchers(HttpMethod.GET, "/api/contatti-disponibilita", "/api/contatti-disponibilita/*")
                        .hasAnyRole("OPT", "OPERATORE")
                .requestMatchers(HttpMethod.POST, "/api/contatti-disponibilita/*/risposta").hasAnyRole("OPT", "OPERATORE")
                .requestMatchers(HttpMethod.POST, "/api/richieste/*/presa-in-carico",
                        "/api/richieste/*/contatti", "/api/contatti-disponibilita/*/assegnazione",
                        "/api/richieste/*/conferma", "/api/richieste/*/rifiuta",
                        "/api/richieste/*/contatti/*/ritiro").hasRole("BANCO")
                .requestMatchers(HttpMethod.GET, "/api/richieste/coda", "/api/richieste/coda/nuove",
                        "/api/richieste/*/candidati", "/api/richieste/*/contatti", "/api/richieste/*/contatti/*",
                        "/api/richieste/*/fasce-accordo").hasRole("BANCO");
    }
}
