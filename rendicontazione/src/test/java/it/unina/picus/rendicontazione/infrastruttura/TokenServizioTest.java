package it.unina.picus.rendicontazione.infrastruttura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/**
 * Token del servizio verso le API interne di PICUS: firmati con la chiave configurata, verificabili con la sua parte
 * pubblica, con le dichiarazioni del contratto e il {@code kid} uguale all'impronta della chiave.
 */
@DisplayName("Token del servizio per utenze")
class TokenServizioTest {

    private static final Instant ADESSO = Instant.parse("2026-12-12T01:00:00Z");

    @Test
    @DisplayName("JWT EdDSA iss=rendicontazione aud=utenze sub=rendicontazione, valido 60 secondi")
    void dichiarazioni() throws Exception {
        KeyPair chiavi = ChiaviEd25519.generaCoppia();
        TokenServizio servizio = new TokenServizio(proprieta(pem(chiavi)), orologio());

        SignedJWT token = SignedJWT.parse(servizio.perUtenze());

        assertThat(token.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.EdDSA);
        assertThat(token.getHeader().getKeyID()).isEqualTo(ChiaviEd25519.impronta(chiavi.getPublic()))
            .isEqualTo(servizio.identificativoChiave());
        assertThat(ChiaviEd25519.verifica(chiavi.getPublic(), token.getSigningInput(), token.getSignature().decode()))
            .isTrue();
        JWTClaimsSet dichiarazioni = token.getJWTClaimsSet();
        assertThat(dichiarazioni.getIssuer()).isEqualTo("rendicontazione");
        assertThat(dichiarazioni.getAudience()).isEqualTo(List.of("utenze"));
        assertThat(dichiarazioni.getSubject()).isEqualTo("rendicontazione");
        assertThat(dichiarazioni.getJWTID()).isNotBlank();
        assertThat(dichiarazioni.getIssueTime().toInstant()).isEqualTo(ADESSO);
        assertThat(dichiarazioni.getExpirationTime().toInstant()).isEqualTo(ADESSO.plusSeconds(60));
        assertThat(SignedJWT.parse(servizio.perUtenze()).getJWTClaimsSet().getJWTID())
            .as("ogni token ha un jti nuovo").isNotEqualTo(dichiarazioni.getJWTID());
    }

    @Test
    @DisplayName("la chiave si legge anche su una riga con \\n letterali, come nel file .env")
    void pemSuUnaRiga() throws Exception {
        KeyPair chiavi = ChiaviEd25519.generaCoppia();
        TokenServizio servizio = new TokenServizio(proprieta(pem(chiavi).replace("\n", "\\n")), orologio());

        SignedJWT token = SignedJWT.parse(servizio.perUtenze());

        assertThat(ChiaviEd25519.verifica(chiavi.getPublic(), token.getSigningInput(), token.getSignature().decode()))
            .isTrue();
    }

    @Test
    @DisplayName("senza chiave usa una chiave effimera; con una chiave non valida non parte")
    void chiaveAssenteOSbagliata() throws Exception {
        TokenServizio effimero = new TokenServizio(proprieta(""), orologio());
        assertThat(SignedJWT.parse(effimero.perUtenze()).getHeader().getKeyID()).isNotBlank();

        assertThatThrownBy(() -> new TokenServizio(proprieta("-----BEGIN PRIVATE KEY-----\nAAAA\n-----END"),
            orologio())).isInstanceOf(IllegalArgumentException.class);
        String pubblica = ChiaviEd25519.pem(ChiaviEd25519.generaCoppia().getPublic());
        assertThatThrownBy(() -> new TokenServizio(proprieta(pubblica), orologio()))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("la chiave pubblica ricavata dalla privata è quella vera")
    void coppiaDallaPrivata() {
        KeyPair chiavi = ChiaviEd25519.generaCoppia();

        KeyPair ricavata = ChiaviEd25519.coppia(ChiaviEd25519.chiavePrivata(pem(chiavi)));

        assertThat(ricavata.getPublic().getEncoded()).isEqualTo(chiavi.getPublic().getEncoded());
        byte[] dati = "x".getBytes(StandardCharsets.UTF_8);
        assertThat(ChiaviEd25519.verifica(chiavi.getPublic(), dati, ChiaviEd25519.firma(ricavata.getPrivate(), dati)))
            .isTrue();
    }

    static String pem(KeyPair chiavi) {
        return "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(
            chiavi.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n";
    }

    private static ProprietaRendicontazione proprieta(String chiave) {
        return new ProprietaRendicontazione(URI.create("http://picus-webapp:8080"), chiave,
            new ProprietaRendicontazione.Relay(50, java.time.Duration.ofSeconds(5), java.time.Duration.ofSeconds(60),
                java.time.Duration.ofDays(30)));
    }

    private static ObjectProvider<Clock> orologio() {
        return new StaticListableBeanFactory(Map.of("orologio", Clock.fixed(ADESSO, ZoneOffset.UTC)))
            .getBeanProvider(Clock.class);
    }
}
