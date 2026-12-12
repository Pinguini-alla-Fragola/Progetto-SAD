package it.unina.picus.comunicazioni.web;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.AccessiImpostazioniBanco;
import it.unina.picus.shared.RegoleHttpModulo;

/**
 * Ruoli richiesti dai percorsi delle comunicazioni: invio, anteprima del testo, riscontri e promemoria del Banco,
 * ricevute di OPT e Operatori, pagina di una comunicazione e centro notifiche di ogni account. Come si conferma la
 * lettura è un'impostazione del Banco: servono le impostazioni sbloccate. La misurazione delle aperture (#262) ha
 * l'interruttore nelle impostazioni protette del Banco, il riepilogo per il Banco e l'immagine pubblica delle email.
 */
@Component
class RegoleHttpComunicazioni implements RegoleHttpModulo {

    private final AccessiImpostazioniBanco impostazioni;

    RegoleHttpComunicazioni(AccessiImpostazioniBanco impostazioni) {
        this.impostazioni = impostazioni;
    }

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        regole.requestMatchers(ImpostazioneLetturaController.PERCORSO).access(impostazioni.soloBancoSbloccato());
        // Il ruolo si controlla prima di leggere il modulo, allegati compresi.
        regole.requestMatchers(HttpMethod.POST, "/api/comunicazioni", "/api/comunicazioni/anteprima")
                .hasRole("BANCO")
                .requestMatchers(HttpMethod.GET, "/api/comunicazioni/inviate",
                        "/api/comunicazioni/destinatari",
                        "/api/comunicazioni/*/riscontri").hasRole("BANCO")
                .requestMatchers(HttpMethod.GET, "/api/comunicazioni/ricevute").hasAnyRole("OPT", "OPERATORE")
                .requestMatchers(MisurazioneApertureController.PERCORSO_IMPOSTAZIONE)
                .access(impostazioni.soloBancoSbloccato())
                .requestMatchers(HttpMethod.GET, MisurazioneApertureController.PERCORSO_RIEPILOGO).hasRole("BANCO")
                .requestMatchers(HttpMethod.GET, "/email/aperture/*").permitAll()
                .requestMatchers("/api/comunicazioni/*/avvisi-email/**").hasRole("BANCO")
                .requestMatchers(HttpMethod.POST, "/api/comunicazioni/*/sollecito").hasRole("BANCO")
                .requestMatchers(HttpMethod.GET, "/comunicazioni/*").hasAnyRole("BANCO", "OPT", "OPERATORE")
                .requestMatchers("/api/notifiche", "/api/notifiche/**").hasAnyRole("BANCO", "OPT", "OPERATORE");
    }
}
