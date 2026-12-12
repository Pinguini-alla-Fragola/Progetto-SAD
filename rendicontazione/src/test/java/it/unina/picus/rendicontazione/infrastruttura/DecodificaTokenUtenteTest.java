package it.unina.picus.rendicontazione.infrastruttura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.JWTClaimsSet;

import it.unina.picus.rendicontazione.TokenUtenteDiProva;
import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;
import it.unina.picus.rendicontazione.comune.Ruolo;

/**
 * Verifica dei token utente inoltrati da PICUS: accetta solo token EdDSA firmati con una chiave del JWKS, per il
 * servizio, non scaduti, di al massimo 60 secondi, con account e ruolo validi.
 */
@DisplayName("Token utente inoltrati da PICUS")
class DecodificaTokenUtenteTest {

    private final TokenUtenteDiProva picus = new TokenUtenteDiProva();
    private final DecodificaTokenUtente decodifica =
        new DecodificaTokenUtente(new ImmutableJWKSet<>(picus.jwks()), Clock.systemUTC());
    private final UUID account = UUID.randomUUID();

    @Test
    @DisplayName("un token valido dà account e ruolo")
    void valido() {
        Jwt jwt = decodifica.decode(picus.token(account, "BANCO"));

        assertThat(IdentitaDaToken.da(jwt)).isEqualTo(new IdentitaAutenticata(account, Ruolo.BANCO));
        assertThat(jwt.getAudience()).containsExactly("rendicontazione");
    }

    @Test
    @DisplayName("tolleranza di 5 secondi sulla scadenza")
    void tolleranza() {
        Instant appenaScaduto = Instant.now().minusSeconds(3);

        Jwt jwt = decodifica.decode(picus.token(account, "OPT", dichiarazioni -> dichiarazioni
            .issueTime(Date.from(appenaScaduto.minusSeconds(60))).expirationTime(Date.from(appenaScaduto))));

        assertThat(jwt.getSubject()).isEqualTo(account.toString());
    }

    @Test
    @DisplayName("scaduto, per un altro destinatario o di un altro emittente: rifiutato")
    void dichiarazioniSbagliate() {
        Instant prima = Instant.now().minus(Duration.ofMinutes(2));
        rifiutato(dichiarazioni -> dichiarazioni.issueTime(Date.from(prima))
            .expirationTime(Date.from(prima.plusSeconds(60))));
        rifiutato(dichiarazioni -> dichiarazioni.audience("utenze"));
        rifiutato(dichiarazioni -> dichiarazioni.audience((String) null));
        rifiutato(dichiarazioni -> dichiarazioni.issuer("rendicontazione"));
        rifiutato(dichiarazioni -> dichiarazioni.expirationTime(Date.from(Instant.now().plus(Duration.ofMinutes(10)))));
        rifiutato(dichiarazioni -> dichiarazioni.expirationTime(null));
        rifiutato(dichiarazioni -> dichiarazioni.jwtID(null));
        rifiutato(dichiarazioni -> dichiarazioni.subject("non-un-uuid"));
        rifiutato(dichiarazioni -> dichiarazioni.claim("ruolo", "AMMINISTRATORE"));
        rifiutato(dichiarazioni -> dichiarazioni.claim("ruolo", null));
    }

    @Test
    @DisplayName("firma di un'altra chiave, kid sconosciuto, algoritmo diverso o testo qualsiasi: rifiutato")
    void firmaSbagliata() {
        assertThatThrownBy(() -> decodifica.decode(picus.tokenConChiaveAltrui(account, "BANCO")))
            .isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> decodifica.decode(picus.tokenConIntestazione(
            new JWSHeader.Builder(JWSAlgorithm.EdDSA).keyID("sconosciuto").build(), account, "BANCO")))
            .isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> decodifica.decode(picus.tokenConIntestazione(
            new JWSHeader.Builder(JWSAlgorithm.EdDSA).build(), account, "BANCO")))
            .isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> decodifica.decode(picus.tokenConIntestazione(
            new JWSHeader.Builder(JWSAlgorithm.HS256).keyID(picus.jwks().getKeys().getFirst().getKeyID()).build(),
            account, "BANCO"))).isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> decodifica.decode("abc.def.ghi")).isInstanceOf(BadJwtException.class);
    }

    private void rifiutato(Consumer<JWTClaimsSet.Builder> modifica) {
        String token = picus.token(account, "OPERATORE", modifica);
        assertThatThrownBy(() -> decodifica.decode(token)).isInstanceOf(BadJwtException.class);
    }
}
