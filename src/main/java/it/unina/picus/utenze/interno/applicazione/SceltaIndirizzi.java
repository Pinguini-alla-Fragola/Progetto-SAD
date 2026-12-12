package it.unina.picus.utenze.interno.applicazione;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import it.unina.picus.utenze.interno.applicazione.Geocodificatore.Coordinate;

/**
 * Firma gli indirizzi suggeriti all'OPT, così il salvataggio accetta solo un indirizzo scelto dall'elenco: via,
 * civico e coordinate vengono dal servizio di localizzazione, mai dal browser. La firma vale per l'OPT e il comune a
 * cui è stato suggerito l'indirizzo e scade dopo {@code DURATA}.
 *
 * <p>La chiave è casuale e resta in memoria: dopo un riavvio una scelta ancora aperta va ripetuta. Il contenuto della
 * scelta è leggibile da chi la riceve (sono dati che il browser ha già), ma non modificabile.</p>
 */
@Component
class SceltaIndirizzi {

    static final Duration DURATA = Duration.ofMinutes(30);
    /** Una scelta valida è lunga poche centinaia di caratteri: oltre non si decodifica nemmeno. */
    static final int LUNGHEZZA_MASSIMA = 1_024;
    private static final String ALGORITMO = "HmacSHA256";
    private static final String SEPARATORE = "\n";
    private static final int PARTI = 6;

    private final SecretKeySpec chiave;
    private final Clock clock;

    SceltaIndirizzi(Clock clock) {
        byte[] casuale = new byte[32];
        new SecureRandom().nextBytes(casuale);
        this.chiave = new SecretKeySpec(casuale, ALGORITMO);
        this.clock = clock;
    }

    /**
     * Firma un indirizzo suggerito.
     *
     * @param opt OPT a cui si suggerisce
     * @param comuneCodice comune del profilo al momento del suggerimento
     * @param indirizzo via e numero civico già normalizzati
     * @param punto coordinate dell'indirizzo
     * @return scelta firmata, da rimandare al salvataggio
     */
    String firma(UUID opt, String comuneCodice, String indirizzo, Coordinate punto) {
        long scadenza = Instant.now(clock).plus(DURATA).getEpochSecond();
        String contenuto = String.join(SEPARATORE, opt.toString(), comuneCodice, indirizzo,
                Double.toString(punto.latitudine()), Double.toString(punto.longitudine()), Long.toString(scadenza));
        byte[] byteContenuto = contenuto.getBytes(StandardCharsets.UTF_8);
        Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
        return base64.encodeToString(byteContenuto) + "." + base64.encodeToString(impronta(byteContenuto));
    }

    /**
     * Controlla una scelta firmata.
     *
     * @param scelta testo ricevuto dal browser
     * @param opt OPT che salva
     * @param comuneCodice comune attuale del profilo
     * @return l'indirizzo con le coordinate, oppure vuoto se la scelta è alterata, scaduta, di un'altra OPT o di un
     *         altro comune
     */
    Optional<SedeScelta> verifica(String scelta, UUID opt, String comuneCodice) {
        if (scelta == null || scelta.length() > LUNGHEZZA_MASSIMA) {
            return Optional.empty();
        }
        int punto = scelta.indexOf('.');
        if (punto <= 0 || scelta.indexOf('.', punto + 1) >= 0) {
            return Optional.empty();
        }
        byte[] contenuto;
        byte[] firma;
        try {
            Base64.Decoder base64 = Base64.getUrlDecoder();
            contenuto = base64.decode(scelta.substring(0, punto));
            firma = base64.decode(scelta.substring(punto + 1));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (!MessageDigest.isEqual(impronta(contenuto), firma)) {
            return Optional.empty();
        }
        String[] parti = new String(contenuto, StandardCharsets.UTF_8).split(SEPARATORE, -1);
        if (parti.length != PARTI || !parti[0].equals(opt.toString()) || !parti[1].equals(comuneCodice)
                || Long.parseLong(parti[5]) < Instant.now(clock).getEpochSecond()) {
            return Optional.empty();
        }
        return Optional.of(new SedeScelta(parti[2],
                new Coordinate(Double.parseDouble(parti[3]), Double.parseDouble(parti[4]))));
    }

    private byte[] impronta(byte[] contenuto) {
        try {
            Mac mac = Mac.getInstance(ALGORITMO);
            mac.init(chiave);
            return mac.doFinal(contenuto);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 non disponibile", e);
        }
    }

    /**
     * Indirizzo scelto dall'elenco, con la sua posizione.
     *
     * @param indirizzo via e numero civico
     * @param punto coordinate
     */
    record SedeScelta(String indirizzo, Coordinate punto) {}
}
