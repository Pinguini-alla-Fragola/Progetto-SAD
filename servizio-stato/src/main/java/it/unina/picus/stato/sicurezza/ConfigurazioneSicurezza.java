package it.unina.picus.stato.sicurezza;

import jakarta.servlet.DispatcherType;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import it.unina.picus.stato.interno.applicazione.ProprietaGestione;

/**
 * Tutto è negato salvo la lettura delle pagine di stato e di gestione, dei dati pubblici e dello stato di salute, e la
 * gestione degli incidenti e delle manutenzioni, riservata a chi presenta il token del team. Il servizio non ha
 * sessioni né cookie.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneSicurezza {
    private static final String[] PUBBLICI = {"/stato/**", "/actuator/health/**", "/gestione", "/gestione/",
            "/gestione/index.html", "/gestione/gestione.css", "/gestione/gestione.js"};
    private static final String[] GESTIONE = {"/gestione/incidenti/**", "/gestione/manutenzioni/**"};
    /** Elenco degli incidenti modificabili: legge dati di gestione, quindi richiede il token come le scritture. */
    private static final String LETTURA_GESTIONE = "/gestione/incidenti";
    private static final String POLITICA_CONTENUTI =
            "default-src 'self'; img-src 'self' data:; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

    /**
     * Il contratto prevede che i dati pubblici siano leggibili da qualunque host: solo lettura di un file senza
     * dati personali, nessuna credenziale e nessun cookie.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration lettura = new CorsConfiguration();
        lettura.setAllowedOrigins(List.of("*")); // NOSONAR java:S5122: lettura pubblica prevista dal contratto
        lettura.setAllowedMethods(List.of("GET", "HEAD"));
        UrlBasedCorsConfigurationSource sorgente = new UrlBasedCorsConfigurationSource();
        sorgente.registerCorsConfiguration("/stato/stato.json", lettura);
        return sorgente;
    }

    @Bean
    SecurityFilterChain catena(HttpSecurity http, ProprietaGestione gestione) {
        http
                .cors(Customizer.withDefaults())
                // Nessun login né logout: il servizio ha solo letture pubbliche.
                .logout(AbstractHttpConfigurer::disable)
                // La gestione si autentica con un'intestazione Authorization e non usa cookie: non c'è una sessione
                // da sfruttare con una richiesta tra siti, quindi il token CSRF non aggiunge protezione.
                .csrf(c -> c.ignoringRequestMatchers(GESTIONE)) // NOSONAR java:S4502: nessun cookie né sessione, l'accesso è un token in intestazione
                .addFilterBefore(new FiltroChiaveGestione(gestione.token()), AuthorizationFilter.class)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h
                        .contentSecurityPolicy(csp -> csp.policyDirectives(POLITICA_CONTENUTI))
                        .referrerPolicy(r -> r.policy(ReferrerPolicy.NO_REFERRER)))
                .authorizeHttpRequests(a -> a
                        // Gli errori (404 di un file mancante, 500) mantengono il loro codice invece di diventare 403;
                        // /error chiamato direttamente resta negato perché non è un dispatch d'errore.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        // HEAD serve ai monitor di disponibilità: Spring MVC lo gestisce già sui metodi GET.
                        .requestMatchers(HttpMethod.GET, PUBBLICI).permitAll()
                        .requestMatchers(HttpMethod.HEAD, PUBBLICI).permitAll()
                        .requestMatchers(HttpMethod.GET, LETTURA_GESTIONE).hasAuthority(FiltroChiaveGestione.PERMESSO)
                        .requestMatchers(HttpMethod.POST, GESTIONE).hasAuthority(FiltroChiaveGestione.PERMESSO)
                        .requestMatchers(HttpMethod.PUT, GESTIONE).hasAuthority(FiltroChiaveGestione.PERMESSO)
                        .anyRequest().denyAll());
        return http.build();
    }
}
