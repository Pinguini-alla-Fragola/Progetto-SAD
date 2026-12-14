package it.unina.picus.shared.interno;

import java.security.PublicKey;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/**
 * Verifica i token con cui un servizio chiama le API interne di PICUS: firma Ed25519 con la chiave pubblica del
 * servizio ({@code PICUS_RENDICONTAZIONE_CHIAVE_PUBBLICA}), {@code iss=rendicontazione}, {@code aud=utenze}, scadenza
 * con 5 secondi di tolleranza tra gli orologi e durata non oltre due minuti. Senza chiave configurata nessun token è
 * valido.
 */
@Component
public class VerificaTokenServizi {

    static final String SERVIZIO = "rendicontazione";
    static final String DESTINATARIO = "utenze";
    private static final Duration TOLLERANZA = Duration.ofSeconds(5);
    private static final Duration DURATA_MASSIMA = Duration.ofMinutes(2);

    private final Optional<JWSVerifier> verificatore;
    private final Clock orologio;

    @Autowired
    VerificaTokenServizi(@Value("${picus.interno.rendicontazione-chiave-pubblica:}") String chiavePubblica,
                         Clock orologio) {
        this(StringUtils.hasText(chiavePubblica) ? ChiaviEd25519.chiavePubblica(chiavePubblica) : null, orologio);
    }

    VerificaTokenServizi(PublicKey chiavePubblica, Clock orologio) {
        this.verificatore = Optional.ofNullable(chiavePubblica).map(FirmaEd25519::verificatore);
        this.orologio = orologio;
    }

    /**
     * Il servizio che ha firmato il token, se il token è valido.
     *
     * @param token token compatto letto da {@code Authorization: Bearer}
     * @return nome del servizio; vuoto se il token non è valido, è scaduto o non è per PICUS
     */
    public Optional<String> servizio(String token) {
        if (verificatore.isEmpty() || token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.EdDSA.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(verificatore.get())) {
                return Optional.empty();
            }
            return valide(jwt.getJWTClaimsSet()) ? Optional.of(SERVIZIO) : Optional.empty();
        } catch (ParseException | JOSEException | IllegalStateException e) {
            return Optional.empty();
        }
    }

    private boolean valide(JWTClaimsSet dichiarazioni) {
        Instant ora = Instant.now(orologio);
        Date scadenza = dichiarazioni.getExpirationTime();
        Date emissione = dichiarazioni.getIssueTime();
        if (scadenza == null || emissione == null) {
            return false;
        }
        Instant scade = scadenza.toInstant();
        Instant emesso = emissione.toInstant();
        return SERVIZIO.equals(dichiarazioni.getIssuer())
                && SERVIZIO.equals(dichiarazioni.getSubject())
                && dichiarazioni.getAudience().contains(DESTINATARIO)
                && !ora.isAfter(scade.plus(TOLLERANZA))
                && !emesso.isAfter(ora.plus(TOLLERANZA))
                && !scade.isAfter(emesso.plus(DURATA_MASSIMA));
    }
}
