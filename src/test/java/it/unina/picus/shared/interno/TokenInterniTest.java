package it.unina.picus.shared.interno;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPair;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetKeyPair;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/** Token interni EdDSA (Ed25519): firma di PICUS, JWKS pubblico e verifica dei token dei servizi. */
@Tag("unit")
@DisplayName("Token interni EdDSA tra PICUS e i servizi")
class TokenInterniTest {

    private static final Instant ORA = Instant.parse("2026-12-12T01:00:00Z");
    private static final Clock OROLOGIO = Clock.fixed(ORA, ZoneOffset.UTC);

    @Test
    @DisplayName("Il token per la Rendicontazione ha iss, aud, sub, ruolo, jti, 60 secondi e il kid del JWKS")
    void tokenPerRendicontazione() throws Exception {
        TokenInterniEd25519 token = new TokenInterniEd25519(ChiaviEd25519.nuova(), OROLOGIO);
        UUID account = UUID.randomUUID();

        SignedJWT jwt = SignedJWT.parse(token.perRendicontazione(account, "OPERATORE"));

        JWTClaimsSet dichiarazioni = jwt.getJWTClaimsSet();
        assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.EdDSA);
        assertThat(jwt.getHeader().getKeyID()).isEqualTo(token.kid());
        assertThat(dichiarazioni.getIssuer()).isEqualTo("picus");
        assertThat(dichiarazioni.getAudience()).containsExactly("rendicontazione");
        assertThat(dichiarazioni.getSubject()).isEqualTo(account.toString());
        assertThat(dichiarazioni.getStringClaim("ruolo")).isEqualTo("OPERATORE");
        assertThat(dichiarazioni.getJWTID()).isNotBlank();
        assertThat(dichiarazioni.getIssueTime()).isEqualTo(Date.from(ORA));
        assertThat(dichiarazioni.getExpirationTime()).isEqualTo(Date.from(ORA.plusSeconds(60)));
    }

    @Test
    @DisplayName("La firma si verifica con la sola chiave pubblica letta dal JWKS")
    void firmaVerificabileDalJwks() throws Exception {
        TokenInterniEd25519 token = new TokenInterniEd25519(ChiaviEd25519.nuova(), OROLOGIO);
        SignedJWT jwt = SignedJWT.parse(token.perRendicontazione(UUID.randomUUID(), "BANCO"));

        Map<String, Object> jwks = token.jwks();
        OctetKeyPair chiave = (OctetKeyPair) JWKSet.parse(jwks).getKeyByKeyId(jwt.getHeader().getKeyID());

        assertThat(chiave.isPrivate()).isFalse();
        assertThat(chiave.getCurve().getName()).isEqualTo("Ed25519");
        assertThat((List<?>) jwks.get("keys")).singleElement()
                .satisfies(voce -> assertThat(((Map<?, ?>) voce).containsKey("d")).isFalse());
        assertThat(jwt.verify(FirmaEd25519.verificatore(daJwk(chiave)))).isTrue();
    }

    @Test
    @DisplayName("Ruolo diverso da BANCO, OPT, OPERATORE: nessun token")
    void ruoloNonValido() {
        TokenInterniEd25519 token = new TokenInterniEd25519(ChiaviEd25519.nuova(), OROLOGIO);

        assertThatThrownBy(() -> token.perRendicontazione(UUID.randomUUID(), "ADMIN"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("La chiave privata PEM PKCS#8, anche su una riga con \\n, dà la stessa chiave pubblica")
    void chiaveDaPem() {
        KeyPair coppia = ChiaviEd25519.nuova();
        String pem = "-----BEGIN PRIVATE KEY-----\\n"
                + Base64.getEncoder().encodeToString(coppia.getPrivate().getEncoded())
                + "\\n-----END PRIVATE KEY-----";

        KeyPair letta = ChiaviEd25519.daChiavePrivata(pem);

        assertThat(letta.getPublic().getEncoded()).isEqualTo(coppia.getPublic().getEncoded());
        assertThat(ChiaviEd25519.chiavePubblica(pemPubblico(coppia)).getEncoded())
                .isEqualTo(coppia.getPublic().getEncoded());
    }

    @Test
    @DisplayName("Token di servizio valido: si riconosce la Rendicontazione")
    void tokenDiServizioValido() {
        KeyPair servizio = ChiaviEd25519.nuova();
        VerificaTokenServizi verifica = new VerificaTokenServizi(servizio.getPublic(), OROLOGIO);

        assertThat(verifica.servizio(tokenServizio(servizio, "rendicontazione", "utenze", ORA, 60)))
                .contains("rendicontazione");
    }

    @Test
    @DisplayName("Token di servizio scaduto, per un altro destinatario, da un altro emittente o firmato da altri: rifiutato")
    void tokenDiServizioNonValidi() {
        KeyPair servizio = ChiaviEd25519.nuova();
        VerificaTokenServizi verifica = new VerificaTokenServizi(servizio.getPublic(), OROLOGIO);

        assertThat(verifica.servizio(tokenServizio(servizio, "rendicontazione", "utenze",
                ORA.minus(Duration.ofSeconds(70)), 60))).as("scaduto da 10 s").isEmpty();
        assertThat(verifica.servizio(tokenServizio(servizio, "rendicontazione", "rendicontazione", ORA, 60)))
                .as("aud sbagliata").isEmpty();
        assertThat(verifica.servizio(tokenServizio(servizio, "picus", "utenze", ORA, 60)))
                .as("iss sbagliato").isEmpty();
        assertThat(verifica.servizio(tokenServizio(ChiaviEd25519.nuova(), "rendicontazione", "utenze", ORA, 60)))
                .as("firma di un'altra chiave").isEmpty();
        assertThat(verifica.servizio(tokenServizio(servizio, "rendicontazione", "utenze", ORA, 3600)))
                .as("durata oltre due minuti").isEmpty();
        assertThat(verifica.servizio("non-un-token")).as("testo qualsiasi").isEmpty();
    }

    @Test
    @DisplayName("Scaduto da meno di 5 secondi: ancora accettato (tolleranza tra gli orologi)")
    void tolleranza() {
        KeyPair servizio = ChiaviEd25519.nuova();
        VerificaTokenServizi verifica = new VerificaTokenServizi(servizio.getPublic(), OROLOGIO);

        assertThat(verifica.servizio(tokenServizio(servizio, "rendicontazione", "utenze",
                ORA.minus(Duration.ofSeconds(63)), 60))).isPresent();
    }

    @Test
    @DisplayName("Senza chiave pubblica configurata nessun token di servizio è valido")
    void senzaChiave() {
        KeyPair servizio = ChiaviEd25519.nuova();
        VerificaTokenServizi verifica = new VerificaTokenServizi((java.security.PublicKey) null, OROLOGIO);

        assertThat(verifica.servizio(tokenServizio(servizio, "rendicontazione", "utenze", ORA, 60))).isEmpty();
    }

    /** Token come lo firma il servizio: {@code sub=rendicontazione}, durata indicata. */
    static String tokenServizio(KeyPair chiave, String emittente, String destinatario, Instant emesso,
                                long secondi) {
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.EdDSA).build(),
                    new JWTClaimsSet.Builder()
                            .issuer(emittente)
                            .audience(List.of(destinatario))
                            .subject("rendicontazione")
                            .jwtID(UUID.randomUUID().toString())
                            .issueTime(Date.from(emesso))
                            .expirationTime(Date.from(emesso.plusSeconds(secondi)))
                            .build());
            jwt.sign(FirmaEd25519.firmatario(chiave.getPrivate()));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String pemPubblico(KeyPair coppia) {
        return "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(coppia.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";
    }

    private static java.security.PublicKey daJwk(OctetKeyPair chiave) throws Exception {
        byte[] prefisso = Base64.getDecoder().decode("MCowBQYDK2VwAyEA");
        byte[] grezza = chiave.getX().decode();
        byte[] codifica = new byte[prefisso.length + grezza.length];
        System.arraycopy(prefisso, 0, codifica, 0, prefisso.length);
        System.arraycopy(grezza, 0, codifica, prefisso.length, grezza.length);
        return java.security.KeyFactory.getInstance("Ed25519")
                .generatePublic(new java.security.spec.X509EncodedKeySpec(codifica));
    }
}
