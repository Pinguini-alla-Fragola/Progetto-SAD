package it.unina.picus.shared;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.WebAttributes;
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
 * Configurazione tecnica della sicurezza web. Non importa nulla dai moduli applicativi e non ne conosce gli URL:
 * il bean AuthenticationProvider (modulo utenze) viene individuato da Spring Security da solo, i ruoli richiesti dai
 * percorsi di ogni modulo arrivano dalle sue {@link RegoleHttpModulo} e gli host esterni letti dalle pagine dalle sue
 * {@link ConnessioniEsterne}.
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

    private static final Set<String> SCHEMI_WEB = Set.of("http", "https");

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
     * Impostazioni del Banco: si leggono e si cambiano solo con la chiave dello sblocco dell'apertura in corso, ottenuto
     * con la password delle impostazioni o con una passkey ({@link SbloccoImpostazioni}). Il registro delle operazioni,
     * con indirizzi IP e account, si legge allo stesso modo.
     */
    static final RequestMatcher IMPOSTAZIONI_BANCO = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher("/api/monitoraggio/configurazione-opt"),
            PathPatternRequestMatcher.withDefaults().matcher("/api/monitoraggio/configurazione-schede"),
            PathPatternRequestMatcher.withDefaults().matcher("/api/richieste/privacy"),
            PathPatternRequestMatcher.withDefaults().matcher("/api/registro/**"));

    /**
     * Passkey dell'account: ogni ruolo gestisce le proprie, il Banco solo con le impostazioni sbloccate. Una passkey
     * del Banco apre le impostazioni: senza questo vincolo chi conosce solo la password dell'account ne registrerebbe
     * una e salterebbe la password delle impostazioni.
     */
    static final RequestMatcher PASSKEY_ACCOUNT =
            PathPatternRequestMatcher.withDefaults().matcher("/api/utenze/passkey/**");

    /** Percorsi che il Banco usa solo con le impostazioni sbloccate: se bloccati, rispondono col codice dedicato. */
    private static final RequestMatcher PROTETTI_DALLO_SBLOCCO =
            new OrRequestMatcher(IMPOSTAZIONI_BANCO, PASSKEY_ACCOUNT);

    private static final String RUOLO_BANCO = "ROLE_BANCO";
    private static final String MESSAGGIO_IMPOSTAZIONI_BLOCCATE =
            "Le impostazioni sono bloccate. Sbloccale con la password delle impostazioni o con una passkey.";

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
     * 403 con il codice {@value SbloccoImpostazioni#CODICE_BLOCCATE}, così l'interfaccia chiede lo sblocco. Le pagine
     * HTML passano l'eccezione alla {@link PaginaErrore}, che distingue un token CSRF scaduto da un ruolo non abilitato.
     */
    private static AccessDeniedHandler accessoNegato(JsonMapper json) {
        return (request, response, eccezione) -> {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            boolean senzaSessione = auth == null || auth instanceof AnonymousAuthenticationToken
                    || !auth.isAuthenticated();
            if (!RichiestaApi.chiedeJson(request)) {
                request.setAttribute(WebAttributes.ACCESS_DENIED_403, eccezione);
                new AccessDeniedHandlerImpl().handle(request, response, eccezione);
            } else if (!senzaSessione && eccezione instanceof AuthorizationDeniedException && banco(auth)
                    && PROTETTI_DALLO_SBLOCCO.matches(request)) {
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

    /** Solo il Banco, e solo con la chiave dello sblocco delle impostazioni in corso. */
    private static AuthorizationManager<RequestAuthorizationContext> impostazioniSbloccate(SbloccoImpostazioni sblocco) {
        return (autenticazione, contesto) ->
                new AuthorizationDecision(banco(autenticazione.get()) && sblocco.consente(contesto.getRequest()));
    }

    /** Ogni account autenticato; il Banco solo con la chiave dello sblocco delle impostazioni in corso. */
    private static AuthorizationManager<RequestAuthorizationContext> passkeyAccount(SbloccoImpostazioni sblocco) {
        return AuthorizationManagers.allOf(AuthenticatedAuthorizationManager.authenticated(),
                (autenticazione, contesto) -> new AuthorizationDecision(
                        !banco(autenticazione.get()) || sblocco.consente(contesto.getRequest())));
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

    /** Anche il registro delle operazioni vive solo nella catena: annotare due volte la stessa richiesta è un errore. */
    @Bean
    FilterRegistrationBean<RegistrazioneOperazioni> registrazioneOperazioniSoloNellaCatena(
            RegistrazioneOperazioni registrazione) {
        FilterRegistrationBean<RegistrazioneOperazioni> filtro = new FilterRegistrationBean<>(registrazione);
        filtro.setEnabled(false);
        return filtro;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ControlloSessione controlloSessione,
                                            RegistrazioneOperazioni registrazioneOperazioni,
                                            SbloccoImpostazioni sbloccoImpostazioni, JsonMapper json,
                                            ObjectProvider<RegoleHttpModulo> moduli,
                                            ObjectProvider<ConnessioniEsterne> connessioni) throws Exception {
        String politicaContenuti = politicaContenuti(connessioni.orderedStream()
                .flatMap(connessione -> connessione.indirizzi().stream()).toList());
        http
                // subito dopo il caricamento della sessione e nell'ordine di inserimento: il registro avvolge il
                // controllo della sessione, CSRF, login e permessi, così annota anche le richieste che respingono
                .addFilterAfter(registrazioneOperazioni, SecurityContextHolderFilter.class)
                // subito dopo il caricamento della sessione: prima di CSRF e dei permessi di ruolo
                .addFilterAfter(controlloSessione, SecurityContextHolderFilter.class)
                .sessionManagement(Customizer.withDefaults())
                .csrf(csrf -> csrf.csrfTokenRequestHandler(new TokenCsrfDaIntestazioneNeiMultipart()))
                .with(new LoginJsonConfigurer(json), Customizer.withDefaults())
                .authorizeHttpRequests(auth -> {
                    regoleComuni(auth);
                    // Impostazioni del Banco: ruolo e sblocco della sessione, prima delle regole per ruolo dei moduli
                    // sugli stessi percorsi.
                    auth.requestMatchers(IMPOSTAZIONI_BANCO).access(impostazioniSbloccate(sbloccoImpostazioni))
                            .requestMatchers(PASSKEY_ACCOUNT).access(passkeyAccount(sbloccoImpostazioni))
                            .requestMatchers("/api/impostazioni/**").hasRole("BANCO");
                    moduli.orderedStream().forEach(modulo -> modulo.applica(auth));
                    // ogni ruolo vede solo la propria area
                    auth.requestMatchers("/banco/**").hasRole("BANCO")
                            .requestMatchers("/opt/**").hasRole("OPT")
                            .requestMatchers("/operatore/**").hasRole("OPERATORE")
                            .anyRequest().authenticated();
                })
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
                        .contentSecurityPolicy(csp -> csp.policyDirectives(politicaContenuti))
                        .referrerPolicy(ref -> ref.policy(ReferrerPolicy.NO_REFERRER))
                        .permissionsPolicyHeader(permessi -> permessi.policy(PERMISSIONS_POLICY))
                        .crossOriginOpenerPolicy(coop -> coop.policy(CrossOriginOpenerPolicy.SAME_ORIGIN)));
        // CSRF attivo di default, session fixation: la sessione viene rigenerata dopo il login.
        return http.build();
    }

    /**
     * Content Security Policy delle risposte: senza indirizzi esterni le connessioni restano sullo stesso host
     * ({@code default-src 'self'}); con indirizzi esterni {@code connect-src} aggiunge solo la loro origine.
     *
     * @param esterni indirizzi letti dalle pagine con {@code fetch} ({@link ConnessioniEsterne})
     * @return le direttive della politica
     */
    static String politicaContenuti(List<URI> esterni) {
        String origini = esterni.stream().map(SecurityConfig::origineWeb).flatMap(Optional::stream).distinct()
                .collect(Collectors.joining(" "));
        return origini.isEmpty() ? CSP : CSP + "; connect-src 'self' " + origini;
    }

    /** Schema, host e porta di un indirizzo http o https; il percorso e la query non entrano nella politica. */
    private static Optional<String> origineWeb(URI indirizzo) {
        String schema = indirizzo.getScheme();
        String host = indirizzo.getHost();
        if (schema == null || host == null || !SCHEMI_WEB.contains(schema.toLowerCase(Locale.ROOT))) {
            return Optional.empty();
        }
        String porta = indirizzo.getPort() < 0 ? "" : ":" + indirizzo.getPort();
        return Optional.of(schema.toLowerCase(Locale.ROOT) + "://" + host.toLowerCase(Locale.ROOT) + porta);
    }

    /** Login, risorse statiche e stato di salute: percorsi tecnici che non appartengono a nessun modulo. */
    private static void regoleComuni(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry auth) {
        // Stato di salute per l'healthcheck di Docker: solo UP/DOWN, senza dettagli (application.yml).
        auth.requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                .requestMatchers("/login", "/error", "/css/**", "/js/**", "/img/**", "/fonts/**", "/favicon.ico")
                .permitAll();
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
