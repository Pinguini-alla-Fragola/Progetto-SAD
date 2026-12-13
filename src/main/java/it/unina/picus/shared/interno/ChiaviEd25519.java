package it.unina.picus.shared.interno;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.interfaces.EdECPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

/**
 * Chiavi Ed25519 lette da PEM, con il solo provider del JDK.
 *
 * <p>Il PEM può arrivare da una variabile d'ambiente su una riga: si accettano anche {@code \n} letterali e la sola
 * parte Base64, senza intestazioni.</p>
 */
final class ChiaviEd25519 {

    static final String ALGORITMO = "Ed25519";
    /** Lunghezza della chiave pubblica grezza e del seme privato. */
    private static final int LUNGHEZZA = 32;

    private ChiaviEd25519() {
    }

    /**
     * Coppia di chiavi dalla chiave privata PKCS#8; la pubblica si ricava dal seme privato.
     *
     * @param pem chiave privata PEM PKCS#8
     * @return coppia di chiavi
     * @throws IllegalArgumentException se il testo non è una chiave privata Ed25519
     */
    static KeyPair daChiavePrivata(String pem) {
        try {
            PrivateKey privata = KeyFactory.getInstance(ALGORITMO)
                    .generatePrivate(new PKCS8EncodedKeySpec(der(pem, "PRIVATE KEY")));
            byte[] seme = ((EdECPrivateKey) privata).getBytes()
                    .orElseThrow(() -> new IllegalArgumentException("Chiave privata Ed25519 senza seme"));
            return daSeme(seme);
        } catch (GeneralSecurityException | ClassCastException e) {
            throw new IllegalArgumentException("Chiave privata Ed25519 non valida", e);
        }
    }

    /**
     * Chiave pubblica X.509 (SubjectPublicKeyInfo).
     *
     * @param pem chiave pubblica PEM
     * @return chiave pubblica
     * @throws IllegalArgumentException se il testo non è una chiave pubblica Ed25519
     */
    static PublicKey chiavePubblica(String pem) {
        try {
            return KeyFactory.getInstance(ALGORITMO).generatePublic(new X509EncodedKeySpec(der(pem, "PUBLIC KEY")));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Chiave pubblica Ed25519 non valida", e);
        }
    }

    /** Coppia nuova, per l'avvio senza chiave configurata e per i test. */
    static KeyPair nuova() {
        try {
            return KeyPairGenerator.getInstance(ALGORITMO).generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Ed25519 non disponibile nel JDK", e);
        }
    }

    /**
     * Chiave pubblica grezza (32 byte, il parametro {@code x} del JWK OKP): gli ultimi byte della codifica X.509.
     *
     * @param pubblica chiave pubblica Ed25519
     * @return i 32 byte della chiave
     */
    static byte[] grezza(PublicKey pubblica) {
        byte[] codifica = pubblica.getEncoded();
        return Arrays.copyOfRange(codifica, codifica.length - LUNGHEZZA, codifica.length);
    }

    /** Il generatore del JDK prende il seme dal generatore casuale: con il seme dato restituisce la stessa coppia. */
    private static KeyPair daSeme(byte[] seme) throws GeneralSecurityException {
        if (seme.length != LUNGHEZZA) {
            throw new IllegalArgumentException("Seme Ed25519 di lunghezza " + seme.length);
        }
        KeyPairGenerator generatore = KeyPairGenerator.getInstance(ALGORITMO);
        generatore.initialize(255, new SemeFisso(seme));
        KeyPair coppia = generatore.generateKeyPair();
        byte[] ottenuto = ((EdECPrivateKey) coppia.getPrivate()).getBytes().orElseThrow();
        if (!Arrays.equals(ottenuto, seme)) {
            throw new IllegalStateException("Il JDK non ha ricavato la chiave pubblica dal seme");
        }
        return coppia;
    }

    private static byte[] der(String pem, String tipo) {
        if (pem == null || pem.isBlank()) {
            throw new IllegalArgumentException("Chiave mancante");
        }
        String base64 = pem.replace("\\n", "\n")
                .replace("-----BEGIN " + tipo + "-----", "")
                .replace("-----END " + tipo + "-----", "")
                .replaceAll("\\s", "");
        try {
            return Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Chiave non in formato PEM " + tipo, e);
        }
    }

    /** Generatore "casuale" che restituisce sempre lo stesso seme. */
    private static final class SemeFisso extends SecureRandom {

        private static final long serialVersionUID = 1L;
        private final transient byte[] seme;

        SemeFisso(byte[] seme) {
            this.seme = seme.clone();
        }

        @Override
        public void nextBytes(byte[] bytes) {
            System.arraycopy(seme, 0, bytes, 0, Math.min(seme.length, bytes.length));
        }
    }
}
