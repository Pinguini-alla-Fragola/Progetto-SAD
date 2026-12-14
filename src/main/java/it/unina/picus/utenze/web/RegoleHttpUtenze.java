package it.unina.picus.utenze.web;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.AccessiImpostazioniBanco;
import it.unina.picus.shared.RegoleHttpModulo;
import it.unina.picus.utenze.api.ConsensiMisurazioneApi;

/**
 * Ruoli richiesti dai percorsi di utenze: attivazione, recupero password, account, tema, menu Aiuto, rubrica,
 * elenco account e profili di OPT e operatori, passkey dell'account e sblocco delle impostazioni del Banco.
 */
@Component
class RegoleHttpUtenze implements RegoleHttpModulo {

    private final AccessiImpostazioniBanco impostazioni;
    private final InformativeAiuto informative;

    RegoleHttpUtenze(AccessiImpostazioniBanco impostazioni, InformativeAiuto informative) {
        this.impostazioni = impostazioni;
        this.informative = informative;
    }

    @Override
    public void applica(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole) {
        regole.requestMatchers(HttpMethod.GET, "/api/auth/csrf", "/recupera", "/attiva").permitAll()
                // Termini e informativa da leggere prima di attivare l'account, quindi anche senza sessione (#262)
                .requestMatchers(HttpMethod.GET, "/legale/*").permitAll()
                .requestMatchers(HttpMethod.GET, "/dati/modello-opt.csv").permitAll()
                // Collegamento dell'app Android al sito (Digital Asset Links): Android lo legge senza sessione
                .requestMatchers(HttpMethod.GET, "/.well-known/assetlinks.json").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/attiva/**", "/api/auth/recupera",
                        "/api/auth/recupera/verifica", "/api/auth/recupera/conferma").permitAll()
                // Accesso con passkey: avvio e completamento della cerimonia, senza sessione (#316)
                .requestMatchers(HttpMethod.POST, "/api/auth/passkey/opzioni", "/api/auth/passkey/accesso")
                .permitAll()
                // Passkey dell'account: ogni ruolo gestisce le proprie, il Banco solo con le impostazioni sbloccate
                .requestMatchers("/api/utenze/passkey/**").access(impostazioni.ogniAccountBancoSbloccato())
                // Sblocco delle impostazioni del Banco: password o passkey, prima di avere la chiave
                .requestMatchers("/api/impostazioni/**").hasRole("BANCO")
                .requestMatchers(HttpMethod.POST, "/api/opt", "/api/opt/*/revoca", "/api/opt/*/reinvia-invito",
                        "/api/opt/*/riattiva", "/api/operatori/*/revoca", "/api/operatori/*/reinvia-invito",
                        "/api/operatori/*/riattiva").hasRole("BANCO")
                .requestMatchers(HttpMethod.PUT, "/api/opt/*/email", "/api/opt/*/anagrafica", "/api/operatori/*/email")
                .hasRole("BANCO")
                .requestMatchers(HttpMethod.GET, "/api/opt/anagrafica.csv").hasRole("BANCO")
                .requestMatchers(HttpMethod.POST, "/api/opt/importazioni", "/api/opt/importazioni/verifica")
                .hasRole("BANCO")
                .requestMatchers(HttpMethod.POST, "/api/utenze/operatori").hasRole("BANCO")
                .requestMatchers("/api/utenze/rubrica", "/api/utenze/account").hasRole("BANCO")
                // Tema dell'interfaccia: ogni account legge e cambia solo il proprio
                .requestMatchers("/api/account/tema").hasAnyRole("BANCO", "OPT", "OPERATORE")
                // Termini e misurazione delle aperture: OPT e operatori, solo i propri (#262)
                .requestMatchers("/api/account/consensi", "/api/account/consensi/**").hasAnyRole("OPT", "OPERATORE")
                .requestMatchers(HttpMethod.GET, ConsensiMisurazioneApi.PERCORSO_PREFERENZE).hasAnyRole("OPT", "OPERATORE")
                // Notifiche dell'app sul dispositivo connesso della sessione
                .requestMatchers("/api/account/dispositivo/notifiche").hasAnyRole("BANCO", "OPT", "OPERATORE")
                // In demo le due informative si leggono anche prima di accedere. Il manuale resta riservato.
                .requestMatchers(informative).permitAll()
                .requestMatchers(HttpMethod.GET, "/aiuto/*").hasAnyRole("BANCO", "OPT", "OPERATORE")
                // Profilo dell'OPT autenticata: sede, referente e foto
                .requestMatchers("/api/opt/profilo", "/api/opt/profilo/**").hasRole("OPT")
                // Profilo dell'operatore autenticato: nome e cognome
                .requestMatchers("/api/operatore/profilo").hasRole("OPERATORE")
                .requestMatchers(HttpMethod.GET, "/api/erogatori/opt/posizioni").hasRole("BANCO")
                .requestMatchers(HttpMethod.GET, "/api/erogatori/opt/*/foto").hasAnyRole("OPT", "BANCO");
    }
}
