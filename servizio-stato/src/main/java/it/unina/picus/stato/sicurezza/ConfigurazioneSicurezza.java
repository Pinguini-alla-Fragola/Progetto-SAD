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
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Tutto è negato salvo la lettura della pagina, dei dati pubblici e dello stato di salute. Il servizio non ha
 * sessioni né cookie; le operazioni di scrittura arriveranno con un controllo dedicato.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneSicurezza {
    private static final String[] PUBBLICI = {"/stato/**", "/fonts/**", "/actuator/health/**"};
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
    SecurityFilterChain catena(HttpSecurity http) {
        http
                .cors(Customizer.withDefaults())
                // Nessun login né logout: il servizio ha solo letture pubbliche.
                .logout(AbstractHttpConfigurer::disable)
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
                        .anyRequest().denyAll());
        return http.build();
    }
}
