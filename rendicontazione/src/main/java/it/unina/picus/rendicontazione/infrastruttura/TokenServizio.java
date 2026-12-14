package it.unina.picus.rendicontazione.infrastruttura;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;

/**
 * Token con cui il servizio si presenta alle API interne di PICUS: JWT EdDSA firmato con
 * {@code RENDICONTAZIONE_CHIAVE}, emittente {@code rendicontazione}, destinatario {@code utenze}, valido 60 secondi.
 * PICUS lo verifica con la chiave pubblica in {@code PICUS_RENDICONTAZIONE_CHIAVE_PUBBLICA}.
 */
@Component
public class TokenServizio {

    /** Emittente dei token del servizio. */
    public static final String EMITTENTE = "rendicontazione";
    /** Destinatario dei token per le API interne di utenze. */
    public static final String DESTINATARIO_UTENZE = "utenze";
    /** Durata di ogni token. */
    public static final Duration DURATA = Duration.ofSeconds(60);

    private static final Logger LOG = LoggerFactory.getLogger(TokenServizio.class);

    private final PrivateKey chiave;
    private final String identificativo;
    private final Clock orologio;

    /**
     * Legge la chiave privata del servizio; senza chiave ne genera una effimera e scrive nel log la parte pubblica.
     *
     * @param proprieta configurazione del servizio
     * @param orologio orologio, se l'applicazione ne definisce uno
     */
    public TokenServizio(ProprietaRendicontazione proprieta, ObjectProvider<Clock> orologio) {
        this.orologio = orologio.getIfAvailable(Clock::systemUTC);
        KeyPair coppia;
        if (proprieta.chiave() == null || proprieta.chiave().isBlank()) {
            coppia = ChiaviEd25519.generaCoppia();
            LOG.warn("RENDICONTAZIONE_CHIAVE non impostata: uso una chiave effimera, valida fino al riavvio. PICUS "
                + "accetta le chiamate interne solo con PICUS_RENDICONTAZIONE_CHIAVE_PUBBLICA uguale a: {}",
                ChiaviEd25519.pem(coppia.getPublic()).replace("\n", "\\n"));
        } else {
            coppia = ChiaviEd25519.coppia(ChiaviEd25519.chiavePrivata(proprieta.chiave()));
        }
        this.chiave = coppia.getPrivate();
        this.identificativo = ChiaviEd25519.impronta(coppia.getPublic());
    }

    /**
     * Identificativo della chiave del servizio, nell'header {@code kid} di ogni token.
     *
     * @return impronta RFC 7638 della chiave pubblica
     */
    public String identificativoChiave() {
        return identificativo;
    }

    /**
     * Token nuovo per una chiamata alle API {@code /interno} di PICUS.
     *
     * @return JWT compatto da mettere nell'header {@code Authorization: Bearer}
     */
    public String perUtenze() {
        Instant adesso = orologio.instant();
        JWSHeader intestazione = new JWSHeader.Builder(JWSAlgorithm.EdDSA).type(JOSEObjectType.JWT)
            .keyID(identificativo).build();
        JWTClaimsSet dichiarazioni = new JWTClaimsSet.Builder()
            .issuer(EMITTENTE)
            .audience(DESTINATARIO_UTENZE)
            .subject(EMITTENTE)
            .jwtID(UUID.randomUUID().toString())
            .issueTime(Date.from(adesso))
            .expirationTime(Date.from(adesso.plus(DURATA)))
            .build();
        String daFirmare = intestazione.toBase64URL() + "." + Base64URL.encode(dichiarazioni.toString());
        byte[] firma = ChiaviEd25519.firma(chiave, daFirmare.getBytes(StandardCharsets.US_ASCII));
        return daFirmare + "." + Base64URL.encode(firma);
    }
}
