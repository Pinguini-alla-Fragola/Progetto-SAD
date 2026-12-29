package it.unina.picus.agenti.web;

import static org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationServerMetadataClaimNames.INTROSPECTION_ENDPOINT;
import static org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationServerMetadataClaimNames.INTROSPECTION_ENDPOINT_AUTH_METHODS_SUPPORTED;

import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.DelegatingOAuth2TokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.JwtGenerator;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;

import it.unina.picus.agenti.interno.applicazione.ChiaviFirma;
import it.unina.picus.agenti.interno.applicazione.ServizioClientAssistenti;
import it.unina.picus.agenti.interno.applicazione.ServizioCollegamenti;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti;
import it.unina.picus.agenti.interno.applicazione.StrumentiAssistenti;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.registro.api.AnnotazioniApi;
import it.unina.picus.shared.ControlloSessione;
import it.unina.picus.shared.LimiteCorpo;
import it.unina.picus.shared.RestaConnesso;
import it.unina.picus.utenze.api.AccessiAssistentiApi;

import tools.jackson.databind.json.JsonMapper;

/**
 * Le due catene di sicurezza degli assistenti AI, prima di quella del browser:
 * <ul>
 *   <li>il server di autorizzazione OAuth 2.1 ({@code /oauth2/**} e i suoi metadati): il consenso si dà con la
 *       sessione di PICUS, i client si riconoscono dal documento al loro {@code client_id} (CIMD) e i token di
 *       rinnovo vivono nel database come collegamenti;</li>
 *   <li>l'endpoint MCP ({@code /mcp}) e i metadati della risorsa protetta: solo token di accesso in
 *       {@code Authorization: Bearer}, nessuna sessione né cookie, i controlli di {@link FiltroChiamateAssistenti} a
 *       ogni chiamata.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneAssistenti {

    /** Pagina del consenso, servita dalla catena del browser. */
    static final String PAGINA_CONSENSO = "/assistenti/consenso";
    private static final String AUTORIZZAZIONE = "/oauth2/authorize";

    @Bean
    IndirizziAssistenti indirizziAssistenti(@Value("${picus.app.base-url}") String baseUrl) {
        return IndirizziAssistenti.da(baseUrl.strip());
    }

    @Bean
    ChiaviAssistenti chiaviAssistenti(ChiaviFirma firma) {
        return ChiaviAssistenti.da(firma.id(), firma.coppia());
    }

    @Bean
    LimiteCorpo limiteCorpoAssistenti() {
        return new LimiteCorpo(PathPatternRequestMatcher.withDefaults().matcher(IndirizziAssistenti.PERCORSO_MCP),
                ProtocolloMcp.DIMENSIONE_MASSIMA);
    }

    @Bean
    ClientAssistenti clientAssistenti(ServizioClientAssistenti client,
            @Value("${picus.agenti.token-accesso:PT10M}") Duration durataAccesso,
            @Value("${picus.agenti.token-rinnovo:P30D}") Duration durataRinnovo) {
        return new ClientAssistenti(client, durataAccesso, durataRinnovo);
    }

    @Bean
    AutorizzazioniAssistenti autorizzazioniAssistenti(ServizioCollegamenti collegamenti, ClientAssistenti client,
            AccessiAssistentiApi accessi, AnnotazioniApi registro, Clock clock) {
        return new AutorizzazioniAssistenti(collegamenti, client, accessi, registro, clock);
    }

    /** Spring MVC associa il percorso al gestore HTTP del protocollo dopo la catena di sicurezza MCP. */
    @Bean(name = IndirizziAssistenti.PERCORSO_MCP, destroyMethod = "chiudi")
    ServerMcp serverMcp(StrumentiAssistenti strumenti, JsonMapper json, IndirizziAssistenti indirizzi) {
        String versione = ConfigurazioneAssistenti.class.getPackage().getImplementationVersion();
        return new ServerMcp(strumenti, json, indirizzi, versione == null ? "sviluppo" : versione);
    }

    @Bean
    @Order(2)
    SecurityFilterChain catenaAutorizzazioneAssistenti(HttpSecurity http, IndirizziAssistenti indirizzi,
            ChiaviAssistenti chiavi, ClientAssistenti client, AutorizzazioniAssistenti autorizzazioni,
            ServizioCollegamenti collegamenti, ServizioImpostazioniAssistenti impostazioni,
            ServizioClientAssistenti clientAssistenti, AccessiAssistentiApi accessi, Clock clock,
            ControlloSessione controlloSessione, RestaConnesso restaConnesso,
            SecurityContextRepository contestiDiSicurezza) throws Exception {
        JwtGenerator accesso = new JwtGenerator(new NimbusJwtEncoder(chiavi.sorgente()));
        accesso.setClock(clock);
        accesso.setJwtCustomizer(TokenAssistenti.contenuto(autorizzazioni, accessi, impostazioni, collegamenti,
                indirizzi));
        var richiesteAutorizzazione = RichiesteAutorizzazioneAssistenti.validatore(indirizzi);
        var percorsi = AuthorizationServerSettings.builder().issuer(indirizzi.emittente())
                .authorizationEndpoint(AUTORIZZAZIONE).build();
        OAuth2AuthorizationServerConfigurer server = new OAuth2AuthorizationServerConfigurer();
        http.securityMatcher(server.getEndpointsMatcher())
                .addFilterBefore(new LimiteRichiesteOAuth(clock), SecurityContextHolderFilter.class)
                .with(server, as -> as
                        .registeredClientRepository(client)
                        .authorizationService(autorizzazioni)
                        .authorizationConsentService(new ConsensiNonRicordati())
                        .authorizationServerSettings(percorsi)
                        .tokenGenerator(new DelegatingOAuth2TokenGenerator(accesso,
                                new TokenAssistenti.Rinnovi(clock)))
                        .clientAuthentication(autenticazione -> autenticazione
                                .authenticationConverters(convertitori ->
                                        convertitori.addFirst(new RinnovoClientPubblico.Convertitore(percorsi)))
                                .authenticationProviders(verifiche ->
                                        verifiche.addFirst(new RinnovoClientPubblico.Verifica(client))))
                        .authorizationEndpoint(autorizzazione -> autorizzazione
                                .consentPage(PAGINA_CONSENSO)
                                .authorizationRequestConverters(convertitori -> convertitori
                                        .replaceAll(RichiesteAutorizzazioneAssistenti::conLetturaPredefinita))
                                .authenticationProviders(verifiche -> verifiche.forEach(verifica -> {
                                    if (verifica instanceof OAuth2AuthorizationCodeRequestAuthenticationProvider p) {
                                        p.setAuthenticationValidator(richiesteAutorizzazione);
                                    }
                                })))
                        .authorizationServerMetadataEndpoint(metadati -> metadati
                                .authorizationServerMetadataCustomizer(dati -> dati
                                        .claims(campi -> {
                                            campi.remove(INTROSPECTION_ENDPOINT);
                                            campi.remove(INTROSPECTION_ENDPOINT_AUTH_METHODS_SUPPORTED);
                                        })
                                        .grantTypes(tipi -> {
                                            tipi.clear();
                                            tipi.add(AuthorizationGrantType.AUTHORIZATION_CODE.getValue());
                                            tipi.add(AuthorizationGrantType.REFRESH_TOKEN.getValue());
                                        })
                                        .tokenEndpointAuthenticationMethods(metodi -> {
                                            metodi.clear();
                                            metodi.add(ClientAuthenticationMethod.NONE.getValue());
                                        })
                                        .tokenRevocationEndpointAuthenticationMethods(metodi -> {
                                            metodi.clear();
                                            metodi.add(ClientAuthenticationMethod.NONE.getValue());
                                        })
                                        .scopes(ambiti -> {
                                            ambiti.clear();
                                            ambiti.add(Ambito.LETTURA.valore());
                                            ambiti.add(Ambito.AZIONI.valore());
                                        })
                                        .claim("client_id_metadata_document_supported", true))))
                // la sessione del browser, come nella catena principale: il consenso è dell'utente collegato
                .addFilterAfter(restaConnesso, SecurityContextHolderFilter.class)
                .addFilterAfter(controlloSessione, SecurityContextHolderFilter.class)
                // dopo la sessione e prima dell'endpoint di autorizzazione, che rifiuterebbe il client non ammesso
                .addFilterAfter(new TentativiNonAmmessi(AUTORIZZAZIONE, PAGINA_CONSENSO, impostazioni,
                        clientAssistenti, accessi), SecurityContextHolderFilter.class)
                .securityContext(contesto -> contesto.securityContextRepository(contestiDiSicurezza))
                .authorizeHttpRequests(regole -> regole.anyRequest().authenticated())
                .exceptionHandling(eccezioni -> eccezioni.defaultAuthenticationEntryPointFor(
                        new LoginUrlAuthenticationEntryPoint("/login"),
                        PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, AUTORIZZAZIONE)));
        return http.build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain catenaMcp(HttpSecurity http, IndirizziAssistenti indirizzi, ChiaviAssistenti chiavi,
            ServizioCollegamenti collegamenti, ServizioImpostazioniAssistenti impostazioni,
            StrumentiAssistenti strumenti, AccessiAssistentiApi accessi, JsonMapper json, Clock clock)
            throws Exception {
        JwtDecoder verificatore = chiavi.verificatore(indirizzi);
        BearerTokenAuthenticationEntryPoint nonAutenticato = new BearerTokenAuthenticationEntryPoint();
        nonAutenticato.setResourceMetadataParameterResolver(richiesta -> indirizzi.metadatiRisorsa());
        FiltroChiamateAssistenti chiamate = new FiltroChiamateAssistenti(collegamenti, impostazioni, strumenti,
                accessi, new LimitiChiamate<>(clock), nonAutenticato, indirizzi, json);
        PathPatternRequestMatcher.Builder percorso = PathPatternRequestMatcher.withDefaults();
        http.securityMatcher(new OrRequestMatcher(percorso.matcher(IndirizziAssistenti.PERCORSO_MCP),
                        percorso.matcher("/.well-known/oauth-protected-resource"),
                        percorso.matcher("/.well-known/oauth-protected-resource/**")))
                .sessionManagement(sessione -> sessione.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                // Protezione CSRF predefinita: le chiamate senza token Bearer si fermano prima con 401 e l'indirizzo
                // dei metadati; quelle con il token, che un altro sito non può allegare, il server delle risorse le
                // esclude già dalla protezione.
                .addFilterBefore(new ChiamateConToken(percorso.matcher(IndirizziAssistenti.PERCORSO_MCP),
                        nonAutenticato), CsrfFilter.class)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .anonymous(Customizer.withDefaults())
                .addFilterBefore(new OrigineAssistenti(OrigineAssistenti.di(indirizzi.emittente())),
                        BearerTokenAuthenticationFilter.class)
                .addFilterAfter(chiamate, AuthorizationFilter.class)
                .oauth2ResourceServer(risorsa -> risorsa
                        .jwt(jwt -> jwt.decoder(verificatore))
                        .authenticationEntryPoint(nonAutenticato)
                        .protectedResourceMetadata(metadati -> metadati.protectedResourceMetadataCustomizer(
                                dati -> dati.resource(indirizzi.risorsa())
                                        .authorizationServer(indirizzi.emittente())
                                        .scopes(ambiti -> {
                                            ambiti.clear();
                                            ambiti.add(Ambito.LETTURA.valore());
                                            ambiti.add(Ambito.AZIONI.valore());
                                        })
                                        .resourceName("PICUS")
                                        .tlsClientCertificateBoundAccessTokens(false))))
                .authorizeHttpRequests(regole -> regole
                        .requestMatchers(IndirizziAssistenti.PERCORSO_MCP)
                        .hasAuthority("SCOPE_" + Ambito.LETTURA.valore())
                        .anyRequest().permitAll());
        return http.build();
    }
}
