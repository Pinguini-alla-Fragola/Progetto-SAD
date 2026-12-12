package it.unina.picus.shared.servizi;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

import it.unina.picus.shared.interno.VerificaTokenServizi;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Catena di sicurezza separata per {@code /interno/**}, prima di quella del browser: niente sessione, cookie né
 * login. Passa solo un token di servizio valido ({@link VerificaTokenServizi}) in {@code Authorization: Bearer};
 * {@code /interno/jwks.json} è pubblico, perché contiene solo la chiave pubblica di PICUS. Senza token valido la
 * risposta è 401, senza redirect, anche con una sessione del browser. La protezione CSRF resta quella predefinita:
 * le rotte interne sono tutte in lettura.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneAccessoInterno {

    /** Permesso dei servizi interni autenticati con il loro token. */
    static final String SERVIZIO_INTERNO = "SERVIZIO_INTERNO";
    private static final String PREFISSO = "Bearer ";

    @Bean
    @Order(1)
    SecurityFilterChain catenaInterna(HttpSecurity http, VerificaTokenServizi verifica) throws Exception {
        http.securityMatcher("/interno/**")
                .sessionManagement(sessione -> sessione.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .anonymous(anonimo -> anonimo.principal("anonimo"))
                .addFilterBefore(new FiltroTokenServizi(verifica), AuthorizationFilter.class)
                .authorizeHttpRequests(regole -> regole
                        .requestMatchers(HttpMethod.GET, "/interno/jwks.json").permitAll()
                        .anyRequest().hasAuthority(SERVIZIO_INTERNO))
                .exceptionHandling(eccezioni -> eccezioni
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)));
        return http.build();
    }

    /** Legge il token di servizio e, se valido, autentica la richiesta senza salvarla da nessuna parte. */
    static final class FiltroTokenServizi extends OncePerRequestFilter {

        private final VerificaTokenServizi verifica;
        private final SecurityContextHolderStrategy contesti = SecurityContextHolder.getContextHolderStrategy();

        FiltroTokenServizi(VerificaTokenServizi verifica) {
            this.verifica = verifica;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest richiesta, HttpServletResponse risposta,
                                        FilterChain catena) throws ServletException, IOException {
            Optional<String> servizio = token(richiesta).flatMap(verifica::servizio);
            if (servizio.isPresent()) {
                SecurityContext contesto = contesti.createEmptyContext();
                contesto.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(servizio.get(), null,
                        List.of(new SimpleGrantedAuthority(SERVIZIO_INTERNO))));
                contesti.setContext(contesto);
            }
            catena.doFilter(richiesta, risposta);
        }

        private static Optional<String> token(HttpServletRequest richiesta) {
            String intestazione = richiesta.getHeader(HttpHeaders.AUTHORIZATION);
            if (intestazione == null || !intestazione.regionMatches(true, 0, PREFISSO, 0, PREFISSO.length())) {
                return Optional.empty();
            }
            return Optional.of(intestazione.substring(PREFISSO.length()).trim());
        }
    }
}
