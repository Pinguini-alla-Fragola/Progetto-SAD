package it.unina.picus.rendicontazione;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.function.Consumer;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.OctetKeyPair;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;

import it.unina.picus.rendicontazione.infrastruttura.ChiaviEd25519;

/**
 * Chiavi e token utente come li produce PICUS (PR A): JWT EdDSA con {@code kid} uguale all'impronta RFC 7638 della
 * chiave, pubblicata in un JWKS con {@code kty=OKP}, {@code crv=Ed25519}, {@code alg=EdDSA}.
 */
public final class TokenUtenteDiProva {

    private final KeyPair chiavi = ChiaviEd25519.generaCoppia();
    private final String kid = ChiaviEd25519.impronta(chiavi.getPublic());

    /**
     * JWKS pubblico con la sola chiave di questi token.
     *
     * @return insieme di chiavi pubbliche
     */
    public JWKSet jwks() {
        return new JWKSet(new OctetKeyPair.Builder(Curve.Ed25519,
            Base64URL.encode(ChiaviEd25519.byteChiavePubblica(chiavi.getPublic())))
            .keyID(kid).algorithm(JWSAlgorithm.EdDSA).keyUse(KeyUse.SIGNATURE).build());
    }

    /**
     * Token valido per 60 secondi.
     *
     * @param account account dell'utente
     * @param ruolo ruolo dell'utente
     * @return JWT compatto
     */
    public String token(UUID account, String ruolo) {
        return token(account, ruolo, dichiarazioni -> { });
    }

    /**
     * Token con dichiarazioni modificate prima della firma.
     *
     * @param account account dell'utente
     * @param ruolo ruolo dell'utente
     * @param modifica modifica delle dichiarazioni
     * @return JWT compatto
     */
    public String token(UUID account, String ruolo, Consumer<JWTClaimsSet.Builder> modifica) {
        return firma(new JWSHeader.Builder(JWSAlgorithm.EdDSA).type(JOSEObjectType.JWT).keyID(kid).build(),
            chiavi, dichiarazioni(account, ruolo, modifica));
    }

    /**
     * Token con lo stesso {@code kid} ma firmato con un'altra chiave.
     *
     * @param account account dell'utente
     * @param ruolo ruolo dell'utente
     * @return JWT con firma estranea
     */
    public String tokenConChiaveAltrui(UUID account, String ruolo) {
        return firma(new JWSHeader.Builder(JWSAlgorithm.EdDSA).keyID(kid).build(), ChiaviEd25519.generaCoppia(),
            dichiarazioni(account, ruolo, dichiarazioni -> { }));
    }

    /**
     * Token con intestazione scelta dalla prova, per esempio un altro algoritmo o un {@code kid} sconosciuto.
     *
     * @param intestazione intestazione JWS
     * @param account account dell'utente
     * @param ruolo ruolo dell'utente
     * @return JWT firmato con la chiave pubblicata
     */
    public String tokenConIntestazione(JWSHeader intestazione, UUID account, String ruolo) {
        return firma(intestazione, chiavi, dichiarazioni(account, ruolo, dichiarazioni -> { }));
    }

    private static JWTClaimsSet dichiarazioni(UUID account, String ruolo, Consumer<JWTClaimsSet.Builder> modifica) {
        Instant adesso = Instant.now();
        JWTClaimsSet.Builder dichiarazioni = new JWTClaimsSet.Builder()
            .issuer("picus").audience("rendicontazione").subject(account.toString())
            .claim("ruolo", ruolo).jwtID(UUID.randomUUID().toString())
            .issueTime(Date.from(adesso)).expirationTime(Date.from(adesso.plus(Duration.ofSeconds(60))));
        modifica.accept(dichiarazioni);
        return dichiarazioni.build();
    }

    private static String firma(JWSHeader intestazione, KeyPair chiavi, JWTClaimsSet dichiarazioni) {
        String daFirmare = intestazione.toBase64URL() + "." + Base64URL.encode(dichiarazioni.toString());
        byte[] firma = ChiaviEd25519.firma(chiavi.getPrivate(), daFirmare.getBytes(StandardCharsets.US_ASCII));
        return daFirmare + "." + Base64URL.encode(firma);
    }
}
