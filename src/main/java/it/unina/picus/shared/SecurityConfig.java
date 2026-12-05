package it.unina.picus.shared;

import java.io.IOException;
import java.util.Map;
import java.util.function.Supplier;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.CrossOriginOpenerPolicyHeaderWriter.CrossOriginOpenerPolicy;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import tools.jackson.databind.json.JsonMapper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Configurazione tecnica della sicurezza web. Non importa nulla dai moduli applicativi:
 * il bean AuthenticationProvider (modulo utenze) viene individuato da Spring Security da solo.
 */
@Configuration
@EnableWebSecurity
class SecurityConfig {

    private static final String CSP = String.join("; ",
            "default-src 'self'",
            "img-src 'self' data:",
            "object-src 'none'",
            "base-uri 'self'",
            "form-action 'self'",
            "frame-ancestors 'none'");

    /** Funzioni del browser non usate da PICUS: resta solo lo schermo intero, per la mappa degli erogatori. */
    private static final String PERMISSIONS_POLICY = String.join(", ",
            "camera=()",
            "microphone=()",
            "geolocation=()",
            "payment=()",
            "usb=()",
            "fullscreen=(self)");

    private static final PathPatternRequestMatcher USCITA_API =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/logout");
    private static final PathPatternRequestMatcher USCITA_FORM =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/logout");

    /**
     * Impostazioni del Banco: si leggono e si cambiano solo dopo lo sblocco con la password delle impostazioni
     * ({@link SbloccoImpostazioni}). L'ultima voce non legge nulla: segnala che il Banco sta lavorando e rinnova lo
     * sblocco come ogni altra.
     */
    static final RequestMatcher IMPOSTAZIONI_BANCO = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher("/api/monitoraggio/configurazione-opt"),
            PathPatternRequestMatcher.withDefaults().matcher("/api/monitoraggio/tracciati/**"),
            PathPatternRequestMatcher.withDefaults().matcher("/api/richieste/privacy"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/impostazioni/sblocco/attivita"));

    private static final String RUOLO_BANCO = "ROLE_BANCO";
    private static final String MESSAGGIO_IMPOSTAZIONI_BLOCCATE =
            "Le impostazioni sono bloccate. Sbloccale con la password delle impostazioni.";

    /** Messaggio generico di attesa solo per il blocco temporaneo, messaggio generico di errore per il resto. */
    private static final AuthenticationFailureHandler ESITO_NEGATIVO = (request, response, eccezione) ->
            response.sendRedirect(request.getContextPath()
                    + (eccezione instanceof LockedException ? "/login?attesa" : "/login?error"));

    /**
     * Senza autenticazione valida: le pagine HTML rimandano al login (302), le API ricevono 401
     * senza redirect (vedi {@link RichiestaApi}).
     */
    private static final AuthenticationEntryPoint NON_AUTENTICATO = (request, response, eccezione) -> {
        if (RichiestaApi.chiedeJson(request)) {
            new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED).commence(request, response, eccezione);
        } else {
            new LoginUrlAuthenticationEntryPoint("/login").commence(request, response, eccezione);
        }
    };

    /**
     * Accesso negato dopo il controllo CSRF. Senza sessione valida una API riceve 401 anche se manca il
     * token CSRF (che senza sessione non può esistere); con sessione valida il token mancante o un
     * ruolo non abilitato danno 403, come per le pagine HTML. Il Banco che chiama le impostazioni bloccate riceve
     * 403 con il codice {@value SbloccoImpostazioni#CODICE_BLOCCATE}, così l'interfaccia chiede lo sblocco.
     */
    private static AccessDeniedHandler accessoNegato(JsonMapper json) {
        return (request, response, eccezione) -> {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            boolean senzaSessione = auth == null || auth instanceof AnonymousAuthenticationToken
                    || !auth.isAuthenticated();
            if (!RichiestaApi.chiedeJson(request)) {
                new AccessDeniedHandlerImpl().handle(request, response, eccezione);
            } else if (!senzaSessione && eccezione instanceof AuthorizationDeniedException && banco(auth)
                    && IMPOSTAZIONI_BANCO.matches(request)) {
                impostazioniBloccate(json, response);
            } else {
                response.setStatus((senzaSessione ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN).value());
            }
        };
    }

    private static void impostazioniBloccate(JsonMapper json, HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        json.writeValue(response.getOutputStream(),
                new ErroreApi(SbloccoImpostazioni.CODICE_BLOCCATE, MESSAGGIO_IMPOSTAZIONI_BLOCCATE, Map.of()));
    }

    /** Solo il Banco, e solo con le impostazioni sbloccate nella sessione. */
    private static AuthorizationManager<RequestAuthorizationContext> impostazioniSbloccate(SbloccoImpostazioni sblocco) {
        return (autenticazione, contesto) ->
                new AuthorizationDecision(banco(autenticazione.get()) && sblocco.consente(contesto.getRequest()));
    }

    private static boolean banco(Authentication autenticazione) {
        return autenticazione != null && autenticazione.isAuthenticated()
                && autenticazione.getAuthorities().stream().anyMatch(a -> RUOLO_BANCO.equals(a.getAuthority()));
    }

    /** Il controllo sessione vive solo nella catena di sicurezza: niente seconda registrazione come filtro servlet. */
    @Bean
    FilterRegistrationBean<ControlloSessione> controlloSessioneSoloNellaCatena(ControlloSessione controllo) {
        FilterRegistrationBean<ControlloSessione> registrazione = new FilterRegistrationBean<>(controllo);
        registrazione.setEnabled(false);
        return registrazione;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ControlloSessione controlloSessione,
                                            SbloccoImpostazioni sbloccoImpostazioni, JsonMapper json) throws Exception {
        http
                // subito dopo il caricamento della sessione: prima di CSRF e dei permessi di ruolo
                .addFilterAfter(controlloSessione, SecurityContextHolderFilter.class)
                .sessionManagement(Customizer.withDefaults())
                .csrf(csrf -> csrf.csrfTokenRequestHandler(new TokenCsrfDaIntestazioneNeiMultipart()))
                .with(new LoginJsonConfigurer(json), Customizer.withDefaults())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf", "/recupera", "/attiva").permitAll()
                        .requestMatchers(HttpMethod.GET, "/dati/modello-opt.csv").permitAll()
                        // Stato di salute per l'healthcheck di Docker: solo UP/DOWN, senza dettagli (application.yml).
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/attiva", "/api/auth/attiva/**", "/api/auth/recupera",
                                "/api/auth/recupera/verifica", "/api/auth/recupera/conferma").permitAll()
                        // Pagina pubblica sullo stato dei servizi: consultabile senza sessione.
                        .requestMatchers(HttpMethod.GET, "/stato/**").permitAll()
                        .requestMatchers("/login", "/error", "/css/**", "/js/**", "/img/**", "/fonts/**", "/favicon.ico").permitAll()
                        // Impostazioni del Banco: ruolo e sblocco della sessione, prima di ogni altra regola sugli stessi percorsi.
                        .requestMatchers(IMPOSTAZIONI_BANCO).access(impostazioniSbloccate(sbloccoImpostazioni))
                        .requestMatchers("/api/impostazioni/**").hasRole("BANCO")
                        .requestMatchers(HttpMethod.POST, "/api/opt", "/api/opt/*/revoca", "/api/opt/*/reinvia-invito", "/api/operatori/*/revoca",
                                "/api/operatori/*/reinvia-invito").hasRole("BANCO")
                        .requestMatchers(HttpMethod.POST, "/api/richieste").hasRole("OPT")
                        .requestMatchers(HttpMethod.GET, "/api/richieste/mie", "/api/richieste/modulo").hasRole("OPT")
                        .requestMatchers("/api/richieste/privacy").hasRole("BANCO")
                        .requestMatchers(HttpMethod.POST, "/api/opt/importazioni").hasRole("BANCO")
                        .requestMatchers(HttpMethod.GET, "/api/contatti-disponibilita", "/api/contatti-disponibilita/*")
                                .hasAnyRole("OPT", "OPERATORE")
                        .requestMatchers(HttpMethod.POST, "/api/contatti-disponibilita/*/risposta").hasAnyRole("OPT", "OPERATORE")
                        .requestMatchers(HttpMethod.POST, "/api/richieste/*/presa-in-carico",
                                "/api/richieste/*/contatti", "/api/contatti-disponibilita/*/assegnazione",
                                "/api/richieste/*/conferma", "/api/richieste/*/rifiuta").hasRole("BANCO")
                        .requestMatchers(HttpMethod.GET, "/api/richieste/coda", "/api/richieste/*/candidati",
                                "/api/richieste/*/contatti", "/api/richieste/*/contatti/*",
                                "/api/richieste/*/fasce-accordo").hasRole("BANCO")
                        // Monitoraggio conteggi trimestrali OPT (#43)
                        .requestMatchers(HttpMethod.POST, "/api/monitoraggio/conteggi-opt").hasRole("OPT")
                        .requestMatchers(HttpMethod.GET, "/api/monitoraggio/conteggi-opt").hasAnyRole("OPT", "BANCO")
                        .requestMatchers(HttpMethod.GET, "/api/monitoraggio/categorie").hasAnyRole("OPT", "BANCO")
                        .requestMatchers(HttpMethod.POST, "/api/utenze/operatori").hasRole("BANCO")
                        .requestMatchers("/api/utenze/rubrica").hasRole("BANCO")
                        // Sede e foto dell'OPT per la mappa degli erogatori
                        .requestMatchers("/api/opt/profilo/**").hasRole("OPT")
                        .requestMatchers(HttpMethod.GET, "/api/erogatori/opt/posizioni").hasRole("BANCO")
                        .requestMatchers(HttpMethod.GET, "/api/erogatori/opt/*/foto").hasAnyRole("OPT", "BANCO")
                        .requestMatchers(HttpMethod.GET, "/api/catalogo/offerte-opt/*").hasAnyRole("OPT", "BANCO")
                        .requestMatchers(HttpMethod.HEAD, "/api/catalogo/offerte-opt/*").hasAnyRole("OPT", "BANCO")
                        .requestMatchers("/api/catalogo/offerte-opt/misure/*").hasRole("OPT")
                        .requestMatchers(HttpMethod.GET, "/api/catalogo/offerte-opt/*/fasce",
                                "/api/catalogo/offerte-opt/*/occorrenze").hasAnyRole("OPT", "BANCO")
                        .requestMatchers("/api/catalogo/offerte-opt/misure/*/fasce",
                                "/api/catalogo/offerte-opt/misure/*/fasce/*").hasRole("OPT")
                        .requestMatchers(HttpMethod.GET, "/api/catalogo/misure/tutte").hasRole("BANCO")
                        .requestMatchers(HttpMethod.POST, "/api/catalogo/misure",
                                "/api/catalogo/misure/*/disattivazione").hasRole("BANCO")
                        .requestMatchers(HttpMethod.PUT, "/api/catalogo/misure/*").hasRole("BANCO")
                        // Comunicazioni: il ruolo si controlla prima di leggere il modulo, allegati compresi.
                        .requestMatchers(HttpMethod.POST, "/api/comunicazioni").hasRole("BANCO")
                        .requestMatchers(HttpMethod.GET, "/api/comunicazioni/inviate",
                                "/api/comunicazioni/destinatari",
                                "/api/comunicazioni/*/riscontri").hasRole("BANCO")
                        .requestMatchers(HttpMethod.GET, "/api/comunicazioni/ricevute").hasAnyRole("OPT", "OPERATORE")
                        .requestMatchers("/api/comunicazioni/*/avvisi-email/**").hasRole("BANCO")
                        // ogni ruolo vede solo la propria area
                        .requestMatchers("/banco/**").hasRole("BANCO")
                        .requestMatchers("/opt/**").hasRole("OPT")
                        .requestMatchers("/operatore/**").hasRole("OPERATORE")
                        .requestMatchers("/api/monitoraggio/schede-operatore",
                                "/api/monitoraggio/schede-operatore/modulo",
                                "/api/monitoraggio/schede-operatore/mie").hasRole("OPERATORE")
                        .requestMatchers("/api/monitoraggio/schede-operatore/ricevute",
                                "/api/monitoraggio/schede-operatore/ricevute/riepilogo").hasRole("BANCO")
                        .requestMatchers("/api/monitoraggio/schede-operatore/*").hasAnyRole("BANCO", "OPERATORE")
                        .anyRequest().authenticated())
                .exceptionHandling(eccezioni -> eccezioni
                        .authenticationEntryPoint(NON_AUTENTICATO)
                        .accessDeniedHandler(accessoNegato(json)))
                .formLogin(form -> form
                        .loginPage("/login")
                        .failureHandler(ESITO_NEGATIVO)
                        // false: dopo il login torna alla pagina richiesta in origine, altrimenti "/"
                        .defaultSuccessUrl("/", false)
                        .permitAll())
                .logout(logout -> logout
                        .logoutRequestMatcher(new OrRequestMatcher(USCITA_API, USCITA_FORM))
                        .logoutSuccessHandler((request, response, authentication) -> {
                            if (USCITA_API.matches(request)) {
                                response.setStatus(HttpStatus.NO_CONTENT.value());
                            } else {
                                response.sendRedirect(request.getContextPath() + "/login?logout");
                            }
                        })
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID"))
                // HSTS resta il predefinito di Spring Security: solo sulle richieste HTTPS, anche dietro il proxy
                // quando PICUS_FORWARD_HEADERS=native.
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CSP))
                        .referrerPolicy(ref -> ref.policy(ReferrerPolicy.NO_REFERRER))
                        .permissionsPolicyHeader(permessi -> permessi.policy(PERMISSIONS_POLICY))
                        .crossOriginOpenerPolicy(coop -> coop.policy(CrossOriginOpenerPolicy.SAME_ORIGIN)));
        // CSRF attivo di default, session fixation: la sessione viene rigenerata dopo il login.
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    /**
     * Nelle richieste multipart il token CSRF si legge solo dall'header: cercarlo tra i parametri farebbe leggere a
     * Tomcat tutte le parti, fino a 26 MB, prima di respingere una richiesta senza sessione. I moduli multipart
     * dell'interfaccia inviano già il token nell'header (area-client.js); per il resto vale il gestore predefinito.
     */
    private static final class TokenCsrfDaIntestazioneNeiMultipart implements CsrfTokenRequestHandler {

        private static final String MULTIPART = "multipart/";

        private final XorCsrfTokenRequestAttributeHandler predefinito = new XorCsrfTokenRequestAttributeHandler();

        @Override
        public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> token) {
            predefinito.handle(request, response, token);
        }

        @Override
        public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken token) {
            if (multipart(request) && request.getHeader(token.getHeaderName()) == null) {
                return null;
            }
            return predefinito.resolveCsrfTokenValue(request, token);
        }

        private static boolean multipart(HttpServletRequest request) {
            String tipo = request.getContentType();
            return tipo != null && tipo.regionMatches(true, 0, MULTIPART, 0, MULTIPART.length());
        }
    }
}
