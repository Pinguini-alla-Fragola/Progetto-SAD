package it.unina.picus.agenti.web;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;

import it.unina.picus.agenti.interno.applicazione.ServizioCollegamenti;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti;
import it.unina.picus.utenze.api.AccessiAssistentiApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Contenuto dei token degli assistenti e regole per emetterli. Il token di accesso è un JWT per l'endpoint MCP, con
 * l'account come soggetto e il collegamento ({@code cid}); si emette solo se l'account è attivo, con le credenziali del
 * consenso, e se il Banco tiene accesi gli assistenti del suo ruolo. Il token di rinnovo è opaco e si emette anche ai
 * client pubblici: OAuth 2.1 lo consente se cambia a ogni uso, come qui.
 */
final class TokenAssistenti {

    /** Claim con l'identificativo del collegamento. */
    static final String CLAIM_COLLEGAMENTO = "cid";
    /** Claim con il ruolo dell'account. */
    static final String CLAIM_RUOLO = "ruolo";
    /** Claim con la versione delle credenziali al consenso. */
    static final String CLAIM_VERSIONE = "ver";
    /** Claim con l'identificativo del client. */
    static final String CLAIM_CLIENT = "client_id";

    private TokenAssistenti() {
    }

    /**
     * Personalizza il token di accesso e decide se emetterlo.
     *
     * @param autorizzazioni archivio delle autorizzazioni, che riconosce il titolare del consenso
     * @param accessi verifica degli account
     * @param impostazioni interruttori del Banco
     * @param collegamenti collegamenti, chiusi se l'account non passa più la verifica
     * @param indirizzi pubblico dei token
     * @return il personalizzatore per il generatore JWT
     */
    static OAuth2TokenCustomizer<JwtEncodingContext> contenuto(AutorizzazioniAssistenti autorizzazioni,
            AccessiAssistentiApi accessi, ServizioImpostazioniAssistenti impostazioni,
            ServizioCollegamenti collegamenti, IndirizziAssistenti indirizzi) {
        return contesto -> {
            if (!OAuth2TokenType.ACCESS_TOKEN.equals(contesto.getTokenType())) {
                return;
            }
            Authentication principale = contesto.getPrincipal();
            TitolareCollegamento titolare = autorizzazioni.titolare(principale)
                    .orElseThrow(() -> errore(OAuth2ErrorCodes.ACCESS_DENIED, "Consenso non riconosciuto"));
            Optional<IdentitaAutenticata> verificata = accessi.verifica(titolare.accountId(),
                    titolare.versioneCredenziali());
            String collegamento = contesto.getAuthorization() == null ? null : contesto.getAuthorization().getId();
            if (verificata.isEmpty() || verificata.get().ruolo() != titolare.ruolo()) {
                if (collegamento != null) {
                    collegamenti.revoca(collegamento, "account non più valido o password cambiata");
                }
                throw errore(OAuth2ErrorCodes.INVALID_GRANT, "Account non più valido");
            }
            if (!impostazioni.attivi(titolare.ruolo())) {
                throw errore(OAuth2ErrorCodes.ACCESS_DENIED, "Il Banco ha spento gli assistenti AI per questo ruolo");
            }
            contesto.getJwsHeader().algorithm(SignatureAlgorithm.ES256);
            contesto.getClaims()
                    .subject(titolare.accountId().toString())
                    .audience(List.of(indirizzi.risorsa()))
                    .claim(CLAIM_RUOLO, titolare.ruolo().name())
                    .claim(CLAIM_VERSIONE, titolare.versioneCredenziali())
                    .claim(CLAIM_CLIENT, contesto.getRegisteredClient().getClientId());
            if (collegamento != null) {
                contesto.getClaims().claim(CLAIM_COLLEGAMENTO, collegamento);
            }
        };
    }

    private static OAuth2AuthenticationException errore(String codice, String descrizione) {
        return new OAuth2AuthenticationException(new OAuth2Error(codice, descrizione, null));
    }

    /**
     * Generatore dei token di rinnovo: 96 byte casuali, anche per i client pubblici, se il client ha il permesso di
     * rinnovare.
     */
    static final class Rinnovi implements OAuth2TokenGenerator<OAuth2RefreshToken> {

        private static final int BYTE = 96;
        private final SecureRandom casuale = new SecureRandom();
        private final Clock clock;

        Rinnovi(Clock clock) {
            this.clock = clock;
        }

        @Override
        public OAuth2RefreshToken generate(OAuth2TokenContext contesto) {
            if (!OAuth2TokenType.REFRESH_TOKEN.equals(contesto.getTokenType())
                    || !contesto.getRegisteredClient().getAuthorizationGrantTypes()
                    .contains(AuthorizationGrantType.REFRESH_TOKEN)) {
                return null;
            }
            byte[] valore = new byte[BYTE];
            casuale.nextBytes(valore);
            Instant emesso = clock.instant();
            Instant scade = emesso.plus(contesto.getRegisteredClient().getTokenSettings().getRefreshTokenTimeToLive());
            return new OAuth2RefreshToken(Base64.getUrlEncoder().withoutPadding().encodeToString(valore), emesso,
                    scade);
        }
    }
}
