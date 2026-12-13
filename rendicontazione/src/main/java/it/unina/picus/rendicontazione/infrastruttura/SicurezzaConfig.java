package it.unina.picus.rendicontazione.infrastruttura;

import java.net.MalformedURLException;
import java.net.URI;
import java.time.Clock;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.SecurityContext;

import jakarta.servlet.DispatcherType;

/**
 * Il servizio non ha sessioni né cookie: ogni richiesta porta il token con cui PICUS dichiara l'utente
 * ({@code Authorization: Bearer}). Senza token valido la risposta è 401; liveness, readiness e metriche restano
 * aperte perché la porta 8081 sta solo sulla rete interna di Compose. La protezione CSRF resta quella predefinita:
 * il resource server ne esclude solo le richieste che portano un Bearer, che il browser non aggiunge da sé, mentre
 * una scrittura con soli cookie o senza credenziali riceve 403. Nessun cookie autentica: la catena è stateless.
 */
@Configuration(proxyBeanMethods = false)
public class SicurezzaConfig {

    /** Percorso del JWKS pubblico di PICUS. */
    public static final String PERCORSO_JWKS = "/interno/jwks.json";

    /**
     * Catena di sicurezza del servizio.
     *
     * @param http configurazione di Spring Security
     * @param decodifica verifica dei token utente
     * @param risposte risposte 401 e 403 in formato JSON
     * @return catena dei filtri
     * @throws Exception se la configurazione non è valida
     */
    @Bean
    public SecurityFilterChain catenaRendicontazione(HttpSecurity http, JwtDecoder decodifica,
                                                     RisposteSicurezza risposte) throws Exception {
        return http
            .sessionManagement(sessione -> sessione.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(cache -> cache.disable())
            .formLogin(login -> login.disable())
            .httpBasic(basic -> basic.disable())
            .logout(logout -> logout.disable())
            .authorizeHttpRequests(regole -> regole
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .requestMatchers("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness",
                    "/actuator/prometheus").permitAll()
                .anyRequest().authenticated())
            .oauth2ResourceServer(risorse -> risorse
                .jwt(jwt -> jwt.decoder(decodifica).jwtAuthenticationConverter(ruoli()))
                .authenticationEntryPoint(risposte::nonAutenticato)
                .accessDeniedHandler(risposte::negato))
            .exceptionHandling(eccezioni -> eccezioni
                .authenticationEntryPoint(risposte::nonAutenticato)
                .accessDeniedHandler(risposte::negato))
            .build();
    }

    /**
     * Verifica dei token utente con le chiavi pubblicate da PICUS. Le chiavi restano in cache e, se PICUS non
     * risponde, si continua a usare l'ultimo JWKS letto.
     *
     * @param proprieta configurazione del servizio
     * @param orologio orologio, se l'applicazione ne definisce uno
     * @return decodificatore dei token utente
     * @throws MalformedURLException se l'indirizzo di PICUS non è valido
     */
    @Bean
    public JwtDecoder decodificaTokenUtente(ProprietaRendicontazione proprieta, ObjectProvider<Clock> orologio)
        throws MalformedURLException {
        URI jwks = proprieta.picusUrl().resolve(PERCORSO_JWKS);
        JWKSource<SecurityContext> chiavi = JWKSourceBuilder.<SecurityContext>create(jwks.toURL())
            .retrying(true)
            .outageTolerantForever()
            .build();
        return new DecodificaTokenUtente(chiavi, orologio.getIfAvailable(Clock::systemUTC));
    }

    /**
     * Il claim {@code ruolo} diventa l'autorità {@code ROLE_<ruolo>}, il claim {@code sub} il nome dell'utente.
     *
     * @return conversione del token in autenticazione
     */
    static JwtAuthenticationConverter ruoli() {
        JwtGrantedAuthoritiesConverter autorita = new JwtGrantedAuthoritiesConverter();
        autorita.setAuthoritiesClaimName(DecodificaTokenUtente.CLAIM_RUOLO);
        autorita.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter conversione = new JwtAuthenticationConverter();
        conversione.setJwtGrantedAuthoritiesConverter(autorita);
        return conversione;
    }
}
