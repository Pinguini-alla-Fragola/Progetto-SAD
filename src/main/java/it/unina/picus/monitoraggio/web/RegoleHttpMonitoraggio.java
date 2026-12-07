package it.unina.picus.monitoraggio.web;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.RegoleHttpModulo;

/** Ruoli richiesti dai percorsi di monitoraggio: conteggi delle OPT, configurazione e schede degli operatori. */
@Component
class RegoleHttpMonitoraggio implements RegoleHttpModulo {

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        // Conteggi trimestrali OPT (#43)
        regole.requestMatchers(HttpMethod.POST, "/api/monitoraggio/conteggi-opt").hasRole("OPT")
                .requestMatchers(HttpMethod.GET, "/api/monitoraggio/conteggi-opt").hasAnyRole("OPT", "BANCO")
                .requestMatchers(HttpMethod.GET, "/api/monitoraggio/conteggi-opt/rettifica").hasRole("OPT")
                .requestMatchers(HttpMethod.GET, "/api/monitoraggio/categorie").hasAnyRole("OPT", "BANCO")
                .requestMatchers("/api/monitoraggio/schede-operatore",
                        "/api/monitoraggio/schede-operatore/modulo",
                        "/api/monitoraggio/schede-operatore/mie").hasRole("OPERATORE")
                .requestMatchers("/api/monitoraggio/configurazione-opt",
                        "/api/monitoraggio/configurazione-schede").hasRole("BANCO")
                .requestMatchers("/api/monitoraggio/tracciati/**").hasRole("BANCO")
                // Prima della regola con il carattere jolly, che darebbe le ricevute anche agli operatori.
                .requestMatchers("/api/monitoraggio/schede-operatore/ricevute",
                        "/api/monitoraggio/schede-operatore/ricevute/riepilogo").hasRole("BANCO")
                // Rettifiche (#415): solo il titolare, il Banco consulta la scheda ma non la cambia.
                .requestMatchers("/api/monitoraggio/schede-operatore/rettifica").hasRole("OPERATORE")
                .requestMatchers(HttpMethod.PUT, "/api/monitoraggio/schede-operatore/*").hasRole("OPERATORE")
                .requestMatchers("/api/monitoraggio/schede-operatore/*").hasAnyRole("BANCO", "OPERATORE");
    }
}
