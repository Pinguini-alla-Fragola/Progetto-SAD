package it.unina.picus.agenti.interno.applicazione;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import it.unina.picus.agenti.interno.applicazione.ArchivioChiaviFirma.ChiaveSalvata;

/**
 * La chiave con cui PICUS firma i token di accesso degli assistenti. Con {@code picus.agenti.chiave-firma} impostata la
 * coppia EC P-256 si salva nel database, cifrata con AES-256-GCM: dopo un riavvio i token già emessi restano validi e
 * gli assistenti non devono rinnovarli. Senza, come in sviluppo, la chiave è nuova a ogni avvio. Cambiare la chiave
 * configurata invalida i token di accesso ma non i collegamenti: al rinnovo i client ricevono token firmati con una
 * chiave nuova.
 */
@Service
public class ChiaviFirma {

    /** Byte minimi della chiave configurata. */
    public static final int MINIMO_BYTE = 32;

    private static final Logger LOG = LoggerFactory.getLogger(ChiaviFirma.class);
    private static final int IV = 12;
    private static final int ETICHETTA_BIT = 128;
    private static final SecureRandom CASUALE = new SecureRandom();

    private final String id;
    private final KeyPair coppia;

    ChiaviFirma(ArchivioChiaviFirma archivio, @Value("${picus.agenti.chiave-firma:}") String configurata,
            Clock clock) {
        String valore = configurata == null ? "" : configurata.strip();
        if (valore.isEmpty()) {
            LOG.warn("PICUS_AGENTI_CHIAVE_FIRMA non impostata: chiave di firma degli assistenti nuova a ogni avvio");
            this.id = UUID.randomUUID().toString();
            this.coppia = genera();
            return;
        }
        if (valore.getBytes(StandardCharsets.UTF_8).length < MINIMO_BYTE) {
            throw new IllegalStateException("PICUS_AGENTI_CHIAVE_FIRMA deve avere almeno " + MINIMO_BYTE + " byte");
        }
        SecretKeySpec cifratura = new SecretKeySpec(sha256(valore), "AES");
        Optional<ChiaveSalvata> letta = archivio.chiavi().stream()
                .filter(salvata -> decifra(cifratura, salvata.cifrata()).isPresent()).findFirst();
        if (letta.isPresent()) {
            this.id = letta.get().id();
            this.coppia = decifra(cifratura, letta.get().cifrata()).orElseThrow();
            LOG.info("Chiave di firma degli assistenti {} letta dal database", id);
        } else {
            this.id = UUID.randomUUID().toString();
            this.coppia = genera();
            archivio.salva(new ChiaveSalvata(id, cifra(cifratura, coppia), clock.instant()));
            LOG.info("Chiave di firma degli assistenti {} creata e salvata", id);
        }
    }

    /** {@return identificativo della chiave, per l'intestazione {@code kid}} */
    public String id() {
        return id;
    }

    /** {@return la coppia EC P-256 con cui si firmano i token} */
    public KeyPair coppia() {
        return coppia;
    }

    private static KeyPair genera() {
        try {
            KeyPairGenerator generatore = KeyPairGenerator.getInstance("EC");
            generatore.initialize(new ECGenParameterSpec("secp256r1"));
            return generatore.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Chiave EC P-256 non disponibile", e);
        }
    }

    /** Formato in chiaro: lunghezza della parte privata (4 byte), PKCS#8 privata, X.509 pubblica. */
    static String cifra(SecretKeySpec chiave, KeyPair coppia) {
        byte[] privata = coppia.getPrivate().getEncoded();
        byte[] pubblica = coppia.getPublic().getEncoded();
        ByteBuffer chiaro = ByteBuffer.allocate(4 + privata.length + pubblica.length);
        chiaro.putInt(privata.length).put(privata).put(pubblica);
        try {
            byte[] iv = new byte[IV];
            CASUALE.nextBytes(iv);
            Cipher cifrario = Cipher.getInstance("AES/GCM/NoPadding");
            cifrario.init(Cipher.ENCRYPT_MODE, chiave, new GCMParameterSpec(ETICHETTA_BIT, iv));
            byte[] cifrato = cifrario.doFinal(chiaro.array());
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(IV + cifrato.length).put(iv).put(cifrato)
                    .array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cifratura della chiave di firma non riuscita", e);
        }
    }

    /** {@return la coppia; vuota se cifrata con un'altra chiave o non leggibile} */
    static Optional<KeyPair> decifra(SecretKeySpec chiave, String cifrata) {
        try {
            byte[] dati = Base64.getDecoder().decode(cifrata);
            Cipher cifrario = Cipher.getInstance("AES/GCM/NoPadding");
            cifrario.init(Cipher.DECRYPT_MODE, chiave, new GCMParameterSpec(ETICHETTA_BIT, dati, 0, IV));
            ByteBuffer chiaro = ByteBuffer.wrap(cifrario.doFinal(dati, IV, dati.length - IV));
            byte[] privata = new byte[chiaro.getInt()];
            chiaro.get(privata);
            byte[] pubblica = new byte[chiaro.remaining()];
            chiaro.get(pubblica);
            KeyFactory fabbrica = KeyFactory.getInstance("EC");
            return Optional.of(new KeyPair(fabbrica.generatePublic(new X509EncodedKeySpec(pubblica)),
                    fabbrica.generatePrivate(new PKCS8EncodedKeySpec(privata))));
        } catch (GeneralSecurityException | RuntimeException e) {
            return Optional.empty();
        }
    }

    static byte[] sha256(String valore) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(valore.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 non disponibile", e);
        }
    }
}
