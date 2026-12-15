package it.unina.picus.agenti.web;

import java.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

import it.unina.picus.agenti.interno.applicazione.ServizioCollegamenti;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.registro.api.AnnotazioniApi;
import it.unina.picus.utenze.api.AccessiAssistentiApi;

/**
 * Autorizzazioni del server di autorizzazione degli assistenti. Quelle in corso (consenso da dare, codice da scambiare)
 * restano in memoria al più dieci minuti; appena il client riceve i token diventano un {@link Collegamento} nel
 * database, di cui si conserva solo l'impronta del token di rinnovo. Al rinnovo l'autorizzazione si ricostruisce dal
 * collegamento, con il titolare del consenso.
 */
final class AutorizzazioniAssistenti implements OAuth2AuthorizationService {

    /** Impronta del token di rinnovo con cui l'autorizzazione è stata riletta, per sostituirlo al rinnovo. */
    static final String ATTRIBUTO_IMPRONTA = AutorizzazioniAssistenti.class.getName() + ".impronta";
    private static final Duration DURATA_IN_CORSO = Duration.ofMinutes(10);
    private static final int MASSIMO_IN_CORSO = 1000;

    private final ServizioCollegamenti collegamenti;
    private final RegisteredClientRepository client;
    private final AccessiAssistentiApi accessi;
    private final AnnotazioniApi registro;
    private final Clock clock;
    private final Map<String, InCorso> inCorso = new ConcurrentHashMap<>();

    AutorizzazioniAssistenti(ServizioCollegamenti collegamenti, RegisteredClientRepository client,
            AccessiAssistentiApi accessi, AnnotazioniApi registro, Clock clock) {
        this.collegamenti = collegamenti;
        this.client = client;
        this.accessi = accessi;
        this.registro = registro;
        this.clock = clock;
    }

    @Override
    public void save(OAuth2Authorization autorizzazione) {
        Instant adesso = clock.instant();
        OAuth2Authorization.Token<OAuth2RefreshToken> rinnovo = autorizzazione.getRefreshToken();
        if (rinnovo == null) {
            pulisci(adesso);
            inCorso.put(autorizzazione.getId(), new InCorso(adesso, autorizzazione));
            return;
        }
        if (rinnovo.isInvalidated()) {
            collegamenti.revoca(autorizzazione.getId(), "token di rinnovo revocato dal client");
            return;
        }
        String improntaLetta = autorizzazione.getAttribute(ATTRIBUTO_IMPRONTA);
        OAuth2RefreshToken token = rinnovo.getToken();
        if (improntaLetta != null) {
            if (!collegamenti.ruota(autorizzazione.getId(), improntaLetta, token.getTokenValue(),
                    token.getIssuedAt(), token.getExpiresAt())) {
                throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
            }
            return;
        }
        nuovoCollegamento(autorizzazione, token, adesso);
    }

    @Override
    public void remove(OAuth2Authorization autorizzazione) {
        inCorso.remove(autorizzazione.getId());
        collegamenti.revoca(autorizzazione.getId(), "autorizzazione rimossa");
    }

    @Override
    public OAuth2Authorization findById(String id) {
        InCorso trovata = inCorso.get(id);
        return trovata == null || scaduta(trovata, clock.instant()) ? null : trovata.autorizzazione();
    }

    @Override
    public OAuth2Authorization findByToken(String token, OAuth2TokenType tipo) {
        if (token == null) {
            return null;
        }
        if (tipo == null) {
            return Optional.ofNullable(cercaInCorso(perStato(token).or(perCodice(token))))
                    .orElseGet(() -> rinnovo(token));
        }
        return switch (tipo.getValue()) {
            case OAuth2ParameterNames.STATE -> cercaInCorso(perStato(token));
            case OAuth2ParameterNames.CODE -> cercaInCorso(perCodice(token));
            case OAuth2ParameterNames.REFRESH_TOKEN -> rinnovo(token);
            default -> null;
        };
    }

    /**
     * Richiesta di autorizzazione che aspetta il consenso di questo utente. La pagina di consenso si apre solo per
     * lei e ne prende il client e l'indirizzo a cui il browser torna dopo la risposta.
     *
     * @param stato valore {@code state} che il server di autorizzazione ha passato alla pagina di consenso
     * @param principale nome di chi ha la sessione del browser
     * @return la richiesta; vuoto se non c'è, è scaduta o aspetta il consenso di un altro utente
     */
    Optional<OAuth2AuthorizationRequest> inAttesaDiConsenso(String stato, String principale) {
        if (stato == null || principale == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(cercaInCorso(perStato(stato)))
                .filter(autorizzazione -> principale.equals(autorizzazione.getPrincipalName()))
                .map(autorizzazione -> autorizzazione.getAttribute(OAuth2AuthorizationRequest.class.getName()));
    }

    /**
     * Consuma l'autorizzazione con una rimozione atomica. Anche se più richieste hanno già validato lo stesso
     * codice, solo quella che lo rimuove può registrare il collegamento.
     */
    private void nuovoCollegamento(OAuth2Authorization autorizzazione, OAuth2RefreshToken token, Instant adesso) {
        InCorso consumata = inCorso.remove(autorizzazione.getId());
        if (consumata == null || scaduta(consumata, adesso)) {
            throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
        }
        Authentication principale = autorizzazione.getAttribute(Principal.class.getName());
        TitolareCollegamento titolare = titolare(principale)
                .orElseThrow(() -> new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT));
        RegisteredClient registrato = client.findById(autorizzazione.getRegisteredClientId());
        if (registrato == null) {
            throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
        }
        Set<Ambito> ambiti = EnumSet.noneOf(Ambito.class);
        autorizzazione.getAuthorizedScopes().stream().map(Ambito::da).flatMap(Optional::stream).forEach(ambiti::add);
        try {
            collegamenti.aggiungi(new Collegamento(autorizzazione.getId(), titolare.accountId(), titolare.ruolo(),
                    titolare.versioneCredenziali(), registrato.getClientId(), registrato.getClientName(), ambiti,
                    adesso, null, token.getExpiresAt(), null), token.getTokenValue(), token.getIssuedAt());
        } catch (DataIntegrityViolationException e) {
            // Il vincolo «un collegamento aperto per account e client» ha fermato un inserimento: il client riceve
            // il rifiuto del codice e ricomincia il collegamento, senza token per un collegamento non salvato.
            throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
        }
        registro.annota(adesso, OperazioniTracciateAgenti.COLLEGATO, 200, titolare.accountId(), titolare.ruolo(),
                null, null);
    }

    /**
     * Titolare del consenso: la sessione del browser al primo scambio, quello riletto dal collegamento ai rinnovi.
     *
     * @param principale principale dell'autorizzazione
     * @return titolare; vuoto se il principale non è di PICUS
     */
    Optional<TitolareCollegamento> titolare(Authentication principale) {
        if (principale == null) {
            return Optional.empty();
        }
        if (principale.getPrincipal() instanceof TitolareCollegamento titolare) {
            return Optional.of(titolare);
        }
        return accessi.titolare(principale.getPrincipal())
                .map(sessione -> new TitolareCollegamento(sessione.identita().accountId(),
                        sessione.identita().ruolo(), sessione.versioneCredenziali()));
    }

    private OAuth2Authorization rinnovo(String token) {
        Optional<Collegamento> trovato = collegamenti.perRinnovo(token);
        if (trovato.isEmpty()) {
            return null;
        }
        Collegamento collegamento = trovato.get();
        RegisteredClient registrato = client.findByClientId(collegamento.clientId());
        if (registrato == null) {
            return null;
        }
        TitolareCollegamento titolare = new TitolareCollegamento(collegamento.accountId(), collegamento.ruolo(),
                collegamento.versioneCredenziali());
        Authentication principale = UsernamePasswordAuthenticationToken.authenticated(titolare, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + collegamento.ruolo().name())));
        Instant emesso = collegamento.creatoIl();
        return OAuth2Authorization.withRegisteredClient(registrato)
                .id(collegamento.id())
                .principalName(titolare.getName())
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizedScopes(collegamento.ambiti().stream().map(Ambito::valore)
                        .collect(Collectors.toSet()))
                .refreshToken(new OAuth2RefreshToken(token, emesso, collegamento.scadeIl()))
                .attribute(Principal.class.getName(), principale)
                .attribute(ATTRIBUTO_IMPRONTA, ServizioCollegamenti.impronta(token))
                .build();
    }

    private OAuth2Authorization cercaInCorso(Predicate<OAuth2Authorization> criterio) {
        Instant adesso = clock.instant();
        return inCorso.values().stream().filter(voce -> !scaduta(voce, adesso))
                .map(InCorso::autorizzazione).filter(criterio).findFirst().orElse(null);
    }

    private static Predicate<OAuth2Authorization> perStato(String token) {
        return autorizzazione -> token.equals(autorizzazione.getAttribute(OAuth2ParameterNames.STATE));
    }

    private static Predicate<OAuth2Authorization> perCodice(String token) {
        return autorizzazione -> {
            OAuth2Authorization.Token<OAuth2AuthorizationCode> codice =
                    autorizzazione.getToken(OAuth2AuthorizationCode.class);
            return codice != null && Objects.equals(token, codice.getToken().getTokenValue());
        };
    }

    private void pulisci(Instant adesso) {
        inCorso.values().removeIf(voce -> scaduta(voce, adesso));
        if (inCorso.size() >= MASSIMO_IN_CORSO) {
            // Troppi consensi lasciati a metà: si scartano i più vecchi piuttosto che crescere senza limite.
            inCorso.entrySet().stream().sorted(Map.Entry.comparingByValue(
                            Comparator.comparing(InCorso::iniziata)))
                    .limit(MASSIMO_IN_CORSO / 10).map(Map.Entry::getKey).toList().forEach(inCorso::remove);
        }
    }

    private static boolean scaduta(InCorso voce, Instant adesso) {
        return !adesso.isBefore(voce.iniziata().plus(DURATA_IN_CORSO));
    }

    private record InCorso(Instant iniziata, OAuth2Authorization autorizzazione) {}
}
