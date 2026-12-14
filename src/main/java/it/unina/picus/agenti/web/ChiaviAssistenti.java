package it.unina.picus.agenti.web;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.UUID;

import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

/**
 * Chiave ES256 che firma i token di accesso degli assistenti. È effimera, nuova a ogni avvio, e non lascia mai il
 * processo: i token di accesso durano dieci minuti e dopo un riavvio il client li rinnova con il token di rinnovo, che
 * vive nel database. Così non c'è una chiave da custodire; con più istanze di PICUS servirebbe una chiave condivisa.
 */
final class ChiaviAssistenti {

    private final ECKey chiave;

    private ChiaviAssistenti(ECKey chiave) {
        this.chiave = chiave;
    }

    /** {@return una chiave P-256 nuova} */
    static ChiaviAssistenti nuove() {
        try {
            KeyPairGenerator generatore = KeyPairGenerator.getInstance("EC");
            generatore.initialize(new ECGenParameterSpec("secp256r1"));
            return da(UUID.randomUUID().toString(), generatore.generateKeyPair());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Chiave EC P-256 non disponibile", e);
        }
    }

    /**
     * @param id identificativo della chiave
     * @param coppia coppia EC P-256
     * @return la chiave di firma dei token
     */
    static ChiaviAssistenti da(String id, KeyPair coppia) {
        return new ChiaviAssistenti(new ECKey.Builder(Curve.P_256, (ECPublicKey) coppia.getPublic())
                .privateKey((ECPrivateKey) coppia.getPrivate())
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(com.nimbusds.jose.JWSAlgorithm.ES256)
                .keyID(id)
                .build());
    }

    /** {@return la chiave per il server di autorizzazione, che la usa per firmare e la pubblica senza parte privata} */
    JWKSource<SecurityContext> sorgente() {
        return new ImmutableJWKSet<>(new JWKSet(chiave));
    }

    /**
     * Verificatore dei token sull'endpoint MCP: firma ES256 di questa chiave, date di validità, emittente PICUS e
     * l'endpoint MCP tra i destinatari.
     *
     * @param indirizzi indirizzi pubblici di PICUS
     * @return il verificatore
     */
    JwtDecoder verificatore(IndirizziAssistenti indirizzi) {
        NimbusJwtDecoder verificatore = NimbusJwtDecoder
                .withJwkSource(new ImmutableJWKSet<>(new JWKSet(chiave.toPublicJWK())))
                .jwsAlgorithm(SignatureAlgorithm.ES256).build();
        verificatore.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(indirizzi.emittente()),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                        destinatari -> destinatari != null && destinatari.contains(indirizzi.risorsa()))));
        return verificatore;
    }
}
