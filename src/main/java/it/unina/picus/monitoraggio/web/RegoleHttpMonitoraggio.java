package it.unina.picus.monitoraggio.web;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.AccessiImpostazioniBanco;
import it.unina.picus.shared.RegoleHttpModulo;

/**
 * Ruoli richiesti dai percorsi del monitoraggio. Operatori e OPT compilano e rettificano la propria scheda; il Banco
 * legge e scarica le schede, riepiloga i trimestri e decide le regole delle rettifiche. Che una scheda sia di chi la
 * chiede lo controllano i casi d'uso. Le regole delle rettifiche e le figure professionali sono impostazioni del Banco:
 * servono le impostazioni sbloccate.
 */
@Component
class RegoleHttpMonitoraggio implements RegoleHttpModulo {

    private final AccessiImpostazioniBanco impostazioni;

    RegoleHttpMonitoraggio(AccessiImpostazioniBanco impostazioni) {
        this.impostazioni = impostazioni;
    }

    private static final String SCHEDE = SchedeController.PERCORSO;

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        regole.requestMatchers("/api/monitoraggio/configurazione-opt", "/api/monitoraggio/configurazione-schede",
                        FigureProfessionaliController.PERCORSO)
                .access(impostazioni.soloBancoSbloccato())
                .requestMatchers("/api/monitoraggio/trimestri/**").hasRole("BANCO")
                .requestMatchers(HttpMethod.POST, SCHEDE).hasAnyRole("OPERATORE", "OPT")
                .requestMatchers(HttpMethod.PUT, SCHEDE + "/*").hasAnyRole("OPERATORE", "OPT")
                .requestMatchers(HttpMethod.GET, SCHEDE + "/modulo", SCHEDE + "/mie").hasAnyRole("OPERATORE", "OPT")
                .requestMatchers(HttpMethod.GET, SCHEDE + "/*", SCHEDE + "/*/excel")
                        .hasAnyRole("BANCO", "OPERATORE", "OPT");
    }
}
