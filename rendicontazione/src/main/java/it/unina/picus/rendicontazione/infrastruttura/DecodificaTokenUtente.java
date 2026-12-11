package it.unina.picus.rendicontazione.infrastruttura;

import java.security.PublicKey;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.MappedJwtClaimSetConverter;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKMatcher;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.KeyType;
import com.nimbusds.jose.jwk.OctetKeyPair;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.SignedJWT;

import it.unina.picus.rendicontazione.comune.Ruolo;

/**
 * Verifica i token con cui PICUS inoltra le richieste degli utenti: firma EdDSA con una chiave del JWKS di PICUS
 * (scelta per {@code kid}), emittente {@code picus}, destinatario {@code rendicontazione}, scadenza con 5 secondi di
 * tolleranza e durata al massimo di 60 secondi, account e ruolo validi. Ogni difetto dà un {@link BadJwtException},
 * cioè una risposta 401.
 */
public class DecodificaTokenUtente implements JwtDecoder {

    /** Emittente dei token utente. */
    public static final String EMITTENTE = "picus";
    /** Destinatario dei token utente. */
    public static final String DESTINATARIO = "rendicontazione";
    /** Claim con il ruolo dell'utente. */
    public static final String CLAIM_RUOLO = "ruolo";

    private static final Duration TOLLERANZA = Duration.ofSeconds(5);
    private static final Duration DURATA_MASSIMA = Duration.ofSeconds(60);
    private static final Set<JWSAlgorithm> ALGORITMI = Set.of(JWSAlgorithm.EdDSA, JWSAlgorithm.Ed25519);

    private final JWKSource<SecurityContext> chiaviPicus;
    private final OAuth2TokenValidator<Jwt> validatore;
    private final Converter<Map<String, Object>, Map<String, Object>> conversione =
        MappedJwtClaimSetConverter.withDefaults(Map.of());

    /**
     * @param chiaviPicus chiavi pubbliche di PICUS, di solito lette da {@code /interno/jwks.json}
     * @param orologio orologio per scadenze e durata
     */
    public DecodificaTokenUtente(JWKSource<SecurityContext> chiaviPicus, Clock orologio) {
        this.chiaviPicus = chiaviPicus;
        JwtTimestampValidator scadenza = new JwtTimestampValidator(TOLLERANZA);
        scadenza.setClock(orologio);
        this.validatore = new DelegatingOAuth2TokenValidator<>(List.of(
            scadenza,
            new JwtIssuerValidator(EMITTENTE),
            new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains(DESTINATARIO)),
            new JwtClaimValidator<Instant>("exp", exp -> exp != null
                && !exp.isAfter(orologio.instant().plus(DURATA_MASSIMA).plus(TOLLERANZA))),
            new JwtClaimValidator<Object>("jti", jti -> jti instanceof String testo && !testo.isBlank()),
            new JwtClaimValidator<Object>("sub", DecodificaTokenUtente::accountValido),
            new JwtClaimValidator<Object>(CLAIM_RUOLO, DecodificaTokenUtente::ruoloValido)));
    }

    @Override
    public Jwt decode(String token) throws JwtException {
        SignedJWT firmato = leggi(token);
        if (!ALGORITMI.contains(firmato.getHeader().getAlgorithm())) {
            throw new BadJwtException("Algoritmo del token non ammesso");
        }
        PublicKey chiave = chiave(firmato.getHeader().getKeyID());
        if (!ChiaviEd25519.verifica(chiave, firmato.getSigningInput(), firmato.getSignature().decode())) {
            throw new BadJwtException("Firma del token non valida");
        }
        Jwt jwt = Jwt.withTokenValue(token)
            .headers(intestazioni -> intestazioni.putAll(firmato.getHeader().toJSONObject()))
            .claims(dichiarazioni -> dichiarazioni.putAll(conversione.convert(dichiarazioni(firmato))))
            .build();
        OAuth2TokenValidatorResult esito = validatore.validate(jwt);
        if (esito.hasErrors()) {
            String descrizione = esito.getErrors().stream().map(OAuth2Error::getDescription).findFirst()
                .orElse("Token non valido");
            throw new JwtValidationException(descrizione, esito.getErrors());
        }
        return jwt;
    }

    private static SignedJWT leggi(String token) {
        try {
            return SignedJWT.parse(token);
        } catch (ParseException e) {
            throw new BadJwtException("Token non leggibile", e);
        }
    }

    private static Map<String, Object> dichiarazioni(SignedJWT firmato) {
        try {
            return firmato.getJWTClaimsSet().getClaims();
        } catch (ParseException e) {
            throw new BadJwtException("Dichiarazioni del token non leggibili", e);
        }
    }

    private PublicKey chiave(String identificativo) {
        if (identificativo == null || identificativo.isBlank()) {
            throw new BadJwtException("Token senza kid");
        }
        JWKMatcher criterio = new JWKMatcher.Builder().keyType(KeyType.OKP).curve(Curve.Ed25519)
            .keyID(identificativo).build();
        List<JWK> trovate;
        try {
            trovate = chiaviPicus.get(new JWKSelector(criterio), null);
        } catch (KeySourceException e) {
            throw new BadJwtException("Chiavi di PICUS non disponibili", e);
        }
        if (trovate.isEmpty()) {
            throw new BadJwtException("Chiave del token sconosciuta");
        }
        return ChiaviEd25519.chiavePubblica(((OctetKeyPair) trovate.getFirst()).getDecodedX());
    }

    private static boolean accountValido(Object sub) {
        if (!(sub instanceof String testo)) {
            return false;
        }
        try {
            UUID.fromString(testo);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean ruoloValido(Object ruolo) {
        if (!(ruolo instanceof String testo)) {
            return false;
        }
        try {
            Ruolo.valueOf(testo);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
