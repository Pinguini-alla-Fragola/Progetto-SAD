package it.unina.picus.agenti.web;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.AccessiImpostazioniBanco;
import it.unina.picus.shared.RegoleHttpModulo;

/**
 * Nella catena del browser: le impostazioni degli assistenti sono del Banco con le impostazioni sbloccate; la pagina
 * del consenso, gli assistenti collegati e le pagine delle azioni da confermare sono di ogni account. {@code /mcp} e
 * {@code /oauth2/**} hanno catene proprie.
 */
@Component
class RegoleHttpAgenti implements RegoleHttpModulo {

    private final AccessiImpostazioniBanco impostazioni;

    RegoleHttpAgenti(AccessiImpostazioniBanco impostazioni) {
        this.impostazioni = impostazioni;
    }

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        regole.requestMatchers(ImpostazioniAssistentiController.PERCORSO + "/**")
                .access(impostazioni.soloBancoSbloccato())
                .requestMatchers("/api/assistenti/collegamenti", "/api/assistenti/collegamenti/**",
                        AccountAssistentiController.ACCOUNT, AccountAssistentiController.AZIONI + "/**",
                        PagineAssistentiController.PAGINA, PagineAzioniController.PAGINA + "/**",
                        ConfigurazioneAssistenti.PAGINA_CONSENSO)
                .hasAnyRole("BANCO", "OPT", "OPERATORE");
    }
}
