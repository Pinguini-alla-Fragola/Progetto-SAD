package it.unina.picus.shared.interno;

import java.security.KeyPair;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.OctetKeyPair;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/**
 * Token interni firmati con la chiave Ed25519 di PICUS ({@code PICUS_CHIAVE_INTERNA}). Senza chiave configurata ne
 * genera una all'avvio, valida fino al riavvio, e lo scrive nel log: va bene in sviluppo e nei test, non con più
 * istanze dietro lo stesso servizio.
 */
@Component
public class TokenInterniEd25519 implements TokenInterni {

    private static final Logger LOG = LoggerFactory.getLogger(TokenInterniEd25519.class);
    static final String EMITTENTE = "picus";
    static final String RENDICONTAZIONE = "rendicontazione";
    private static final Set<String> RUOLI = Set.of("BANCO", "OPT", "OPERATORE");

    private final JWSSigner firmatario;
    private final OctetKeyPair chiavePubblica;
    private final Clock orologio;

    @Autowired
    TokenInterniEd25519(@Value("${picus.interno.chiave:}") String chiave, Clock orologio) {
        this(coppia(chiave), orologio);
    }

    TokenInterniEd25519(KeyPair coppia, Clock orologio) {
        this.firmatario = FirmaEd25519.firmatario(coppia.getPrivate());
        this.chiavePubblica = jwkPubblico(coppia);
        this.orologio = orologio;
    }

    @Override
    public String perRendicontazione(UUID accountId, String ruolo) {
        Objects.requireNonNull(accountId, "accountId");
        if (!RUOLI.contains(ruolo)) {
            throw new IllegalArgumentException("Ruolo non valido per un token interno: " + ruolo);
        }
        Instant ora = Instant.now(orologio);
        JWTClaimsSet dichiarazioni = new JWTClaimsSet.Builder()
                .issuer(EMITTENTE)
                .audience(RENDICONTAZIONE)
                .subject(accountId.toString())
                .claim("ruolo", ruolo)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(ora))
                .expirationTime(Date.from(ora.plusSeconds(DURATA_SECONDI)))
                .build();
        SignedJWT token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.EdDSA)
                .type(JOSEObjectType.JWT).keyID(chiavePubblica.getKeyID()).build(), dichiarazioni);
        try {
            token.sign(firmatario);
        } catch (JOSEException e) {
            throw new IllegalStateException("Token interno non firmato", e);
        }
        return token.serialize();
    }

    /**
     * Chiave pubblica di PICUS in formato JWKS, per chi verifica i suoi token.
     *
     * @return JWKS con la sola chiave pubblica
     */
    public Map<String, Object> jwks() {
        return new JWKSet(chiavePubblica).toJSONObject(true);
    }

    /** Identificativo della chiave, l'impronta RFC 7638 del JWK pubblico. */
    String kid() {
        return chiavePubblica.getKeyID();
    }

    private static KeyPair coppia(String chiave) {
        if (StringUtils.hasText(chiave)) {
            return ChiaviEd25519.daChiavePrivata(chiave);
        }
        LOG.warn("PICUS_CHIAVE_INTERNA non impostata: chiave interna effimera, i token valgono fino al riavvio");
        return ChiaviEd25519.nuova();
    }

    private static OctetKeyPair jwkPubblico(KeyPair coppia) {
        try {
            OctetKeyPair senzaId = new OctetKeyPair.Builder(Curve.Ed25519,
                    Base64URL.encode(ChiaviEd25519.grezza(coppia.getPublic()))).build();
            return new OctetKeyPair.Builder(senzaId)
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.EdDSA)
                    .keyID(senzaId.computeThumbprint().toString())
                    .build();
        } catch (JOSEException e) {
            throw new IllegalStateException("Impronta della chiave interna non calcolata", e);
        }
    }
}
