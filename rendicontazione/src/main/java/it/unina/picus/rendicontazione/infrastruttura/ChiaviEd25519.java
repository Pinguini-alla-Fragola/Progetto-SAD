package it.unina.picus.rendicontazione.infrastruttura;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.EdECPrivateKey;
import java.security.spec.NamedParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.OctetKeyPair;
import com.nimbusds.jose.util.Base64URL;

/**
 * Chiavi e firme Ed25519 con il solo JDK (algoritmo JWS {@code EdDSA}). Nimbus legge e scrive i token, ma per firmare
 * e verificare con Ed25519 vorrebbe Tink o BouncyCastle: il JDK lo fa da sé, senza dipendenze in più.
 */
public final class ChiaviEd25519 {

    private static final String ALGORITMO = "Ed25519";
    /** Intestazione DER X.509 di una chiave pubblica Ed25519, seguita dai 32 byte della chiave. */
    private static final byte[] PREFISSO_X509 = {0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00};
    private static final int LUNGHEZZA_CHIAVE = 32;

    private ChiaviEd25519() {
    }

    /**
     * Legge una chiave privata PKCS#8 in formato PEM. Accetta anche il PEM su una riga, con {@code \n} letterali come
     * nel file {@code .env} di Compose, e il solo contenuto Base64 senza intestazioni.
     *
     * @param pem testo della chiave
     * @return chiave privata Ed25519
     * @throws IllegalArgumentException se il testo non contiene una chiave privata Ed25519
     */
    public static PrivateKey chiavePrivata(String pem) {
        try {
            return KeyFactory.getInstance(ALGORITMO).generatePrivate(new PKCS8EncodedKeySpec(der(pem)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalArgumentException("La chiave privata non è una chiave Ed25519 PKCS#8 in formato PEM", e);
        }
    }

    /**
     * Legge una chiave pubblica X.509 in formato PEM, con le stesse tolleranze di {@link #chiavePrivata(String)}.
     *
     * @param pem testo della chiave
     * @return chiave pubblica Ed25519
     * @throws IllegalArgumentException se il testo non contiene una chiave pubblica Ed25519
     */
    public static PublicKey chiavePubblica(String pem) {
        try {
            return KeyFactory.getInstance(ALGORITMO).generatePublic(new X509EncodedKeySpec(der(pem)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalArgumentException("La chiave pubblica non è una chiave Ed25519 X.509 in formato PEM", e);
        }
    }

    /**
     * Ricostruisce la chiave pubblica dai 32 byte del parametro {@code x} di una JWK di tipo OKP.
     *
     * @param x byte della chiave pubblica
     * @return chiave pubblica Ed25519
     * @throws IllegalArgumentException se i byte non sono una chiave Ed25519
     */
    public static PublicKey chiavePubblica(byte[] x) {
        if (x == null || x.length != LUNGHEZZA_CHIAVE) {
            throw new IllegalArgumentException("Una chiave pubblica Ed25519 ha 32 byte");
        }
        byte[] der = Arrays.copyOf(PREFISSO_X509, PREFISSO_X509.length + LUNGHEZZA_CHIAVE);
        System.arraycopy(x, 0, der, PREFISSO_X509.length, LUNGHEZZA_CHIAVE);
        try {
            return KeyFactory.getInstance(ALGORITMO).generatePublic(new X509EncodedKeySpec(der));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Chiave pubblica Ed25519 non valida", e);
        }
    }

    /**
     * I 32 byte di una chiave pubblica Ed25519, come nel parametro {@code x} di una JWK.
     *
     * @param chiave chiave pubblica Ed25519
     * @return byte della chiave
     */
    public static byte[] byteChiavePubblica(PublicKey chiave) {
        byte[] der = chiave.getEncoded();
        return Arrays.copyOfRange(der, der.length - LUNGHEZZA_CHIAVE, der.length);
    }

    /**
     * Coppia completa a partire dalla sola chiave privata. Il JDK non espone il calcolo della chiave pubblica, ma il
     * generatore di chiavi la ricava dai 32 byte casuali che legge: gli si passano i byte della chiave privata.
     *
     * @param privata chiave privata Ed25519
     * @return la stessa chiave privata con la sua chiave pubblica
     */
    public static KeyPair coppia(PrivateKey privata) {
        byte[] seme = ((EdECPrivateKey) privata).getBytes()
            .orElseThrow(() -> new IllegalArgumentException("Chiave privata senza byte esportabili"));
        try {
            KeyPairGenerator generatore = KeyPairGenerator.getInstance(ALGORITMO);
            generatore.initialize(NamedParameterSpec.ED25519, new SemeFisso(seme));
            KeyPair coppia = generatore.generateKeyPair();
            byte[] prova = "verifica".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            if (!verifica(coppia.getPublic(), prova, firma(privata, prova))) {
                throw new IllegalStateException("Chiave pubblica ricavata non coerente con la privata");
            }
            return coppia;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Il JDK non supporta Ed25519", e);
        }
    }

    /**
     * Identificativo {@code kid} di una chiave: impronta RFC 7638 della sua JWK OKP, come nel JWKS di PICUS.
     *
     * @param chiave chiave pubblica Ed25519
     * @return impronta SHA-256 in Base64URL
     */
    public static String impronta(PublicKey chiave) {
        try {
            return new OctetKeyPair.Builder(Curve.Ed25519, Base64URL.encode(byteChiavePubblica(chiave))).build()
                .computeThumbprint().toString();
        } catch (JOSEException e) {
            throw new IllegalStateException("Impronta della chiave non calcolabile", e);
        }
    }

    /**
     * Genera una coppia di chiavi nuova.
     *
     * @return coppia di chiavi Ed25519
     */
    public static KeyPair generaCoppia() {
        try {
            return KeyPairGenerator.getInstance(ALGORITMO).generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Il JDK non supporta Ed25519", e);
        }
    }

    /**
     * Firma i byte indicati.
     *
     * @param chiave chiave privata
     * @param dati byte da firmare
     * @return firma di 64 byte
     */
    public static byte[] firma(PrivateKey chiave, byte[] dati) {
        try {
            Signature firma = Signature.getInstance(ALGORITMO);
            firma.initSign(chiave);
            firma.update(dati);
            return firma.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Firma Ed25519 non riuscita", e);
        }
    }

    /**
     * Verifica una firma.
     *
     * @param chiave chiave pubblica
     * @param dati byte firmati
     * @param firma firma da verificare
     * @return {@code true} solo se la firma è valida per quei dati e quella chiave
     */
    public static boolean verifica(PublicKey chiave, byte[] dati, byte[] firma) {
        try {
            Signature verifica = Signature.getInstance(ALGORITMO);
            verifica.initVerify(chiave);
            verifica.update(dati);
            return verifica.verify(firma);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    /**
     * Testo PEM di una chiave pubblica, da copiare in {@code PICUS_RENDICONTAZIONE_CHIAVE_PUBBLICA}.
     *
     * @param chiave chiave pubblica
     * @return PEM X.509 su più righe
     */
    public static String pem(PublicKey chiave) {
        return "-----BEGIN PUBLIC KEY-----\n" + Base64.getEncoder().encodeToString(chiave.getEncoded())
            + "\n-----END PUBLIC KEY-----";
    }

    private static byte[] der(String pem) {
        if (pem == null) {
            throw new IllegalArgumentException("Chiave assente");
        }
        String testo = pem.replace("\\n", "\n").replaceAll("-----(BEGIN|END) [A-Z ]+-----", "")
            .replaceAll("\\s", "");
        if (testo.isEmpty()) {
            throw new IllegalArgumentException("Chiave vuota");
        }
        return Base64.getDecoder().decode(testo);
    }

    /** Sorgente «casuale» che restituisce i byte di una chiave privata già nota. */
    private static final class SemeFisso extends SecureRandom {
        private static final long serialVersionUID = 1L;
        private final byte[] seme;

        private SemeFisso(byte[] seme) {
            this.seme = seme.clone();
        }

        @Override
        public void nextBytes(byte[] destinazione) {
            System.arraycopy(seme, 0, destinazione, 0, Math.min(seme.length, destinazione.length));
        }
    }
}
