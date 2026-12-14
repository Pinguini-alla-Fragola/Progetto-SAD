package it.unina.picus.richieste.web;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.AccessiImpostazioniBanco;
import it.unina.picus.shared.RegoleHttpModulo;

/**
 * Ruoli dei percorsi di richieste: invio della OPT, coordinamento, archivio e privacy del Banco, risposte ai contatti
 * e proposte di appuntamento tra Banco ed erogatori, calendario degli appuntamenti di OPT e operatori. La privacy
 * delle descrizioni è un'impostazione del Banco: servono le impostazioni sbloccate.
 */
@Component
class RegoleHttpRichieste implements RegoleHttpModulo {

    private final AccessiImpostazioniBanco impostazioni;

    RegoleHttpRichieste(AccessiImpostazioniBanco impostazioni) {
        this.impostazioni = impostazioni;
    }

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        regole.requestMatchers("/api/richieste/privacy").access(impostazioni.soloBancoSbloccato())
                .requestMatchers(HttpMethod.POST, "/api/richieste").hasRole("OPT")
                .requestMatchers(HttpMethod.GET, "/api/richieste/mie", "/api/richieste/modulo").hasRole("OPT")
                .requestMatchers(HttpMethod.GET, "/api/richieste/appuntamenti").hasAnyRole("OPT", "OPERATORE")
                .requestMatchers(HttpMethod.GET, "/api/contatti-disponibilita", "/api/contatti-disponibilita/*")
                        .hasAnyRole("OPT", "OPERATORE")
                .requestMatchers(HttpMethod.POST, "/api/contatti-disponibilita/*/risposta").hasAnyRole("OPT", "OPERATORE")
                .requestMatchers(HttpMethod.POST, "/api/richieste/*/presa-in-carico",
                        "/api/richieste/*/contatti", "/api/contatti-disponibilita/*/assegnazione",
                        "/api/richieste/*/conferma", "/api/richieste/*/rifiuta",
                        "/api/richieste/*/contatti/*/ritiro", "/api/richieste/coda/apertura").hasRole("BANCO")
                .requestMatchers(HttpMethod.GET, "/api/richieste/coda", "/api/richieste/coda/nuove",
                        "/api/richieste/archivio", "/api/richieste/*/esito",
                        "/api/richieste/*/candidati", "/api/richieste/*/contatti", "/api/richieste/*/contatti/*")
                        .hasRole("BANCO")
                .requestMatchers(HttpMethod.GET, "/api/richieste/*/proposte", "/api/richieste/*/proposte/orari")
                        .hasAnyRole("BANCO", "OPT", "OPERATORE")
                .requestMatchers(HttpMethod.POST, "/api/richieste/*/proposte", "/api/richieste/*/proposte/*/assenso")
                        .hasAnyRole("BANCO", "OPT", "OPERATORE");
    }
}
