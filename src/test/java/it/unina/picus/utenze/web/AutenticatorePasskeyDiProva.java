package it.unina.picus.utenze.web;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Autenticatore WebAuthn software per i test: genera una chiave EC P-256, risponde alle sfide come un dispositivo
 * (attestazione "none", firma ES256) e produce il JSON nel formato di {@code credential.toJSON()}. Riusabile per
 * collaudare passkey e sblocchi che si appoggiano all'archivio delle passkey.
 */
final class AutenticatorePasskeyDiProva {

    static final String RP_ID = "localhost";
    static final String ORIGINE = "http://localhost:8080";

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final SecureRandom CASUALE = new SecureRandom();
    private static final Pattern SFIDA = Pattern.compile("\"challenge\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern USER_ID = Pattern.compile("\"user\"\\s*:\\s*\\{[^}]*\"id\"\\s*:\\s*\"([^\"]+)\"");

    private final KeyPair chiavi;
    private final byte[] idCredenziale = new byte[32];
    private final byte[] hashRp;
    private String userHandle;
    private long contatore;
    private boolean backupIdoneo;
    private boolean backupAttivo;
    private boolean daFrame;
    private boolean senzaDatiCredenziale;

    AutenticatorePasskeyDiProva() {
        try {
            KeyPairGenerator generatore = KeyPairGenerator.getInstance("EC");
            generatore.initialize(new ECGenParameterSpec("secp256r1"));
            this.chiavi = generatore.generateKeyPair();
            this.hashRp = MessageDigest.getInstance("SHA-256").digest(RP_ID.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        CASUALE.nextBytes(idCredenziale);
    }

    /** Imposta i flag BE (sincronizzabile) e BS (sincronizzata) dichiarati nei dati dell'autenticatore. */
    AutenticatorePasskeyDiProva conBackup(boolean idoneo, boolean attivo) {
        this.backupIdoneo = idoneo;
        this.backupAttivo = attivo;
        return this;
    }

    /** Simula una cerimonia partita da un frame di altra origine ({@code crossOrigin: true}). */
    AutenticatorePasskeyDiProva daFrameDiAltraOrigine() {
        this.daFrame = true;
        return this;
    }

    /** Registrazione senza dati della credenziale (flag AT assente). */
    AutenticatorePasskeyDiProva senzaDatiCredenziale() {
        this.senzaDatiCredenziale = true;
        return this;
    }

    /** @return il corpo della conferma di registrazione, dato il JSON delle opzioni del server */
    String registra(String opzioniJson) throws Exception {
        String sfida = trova(SFIDA, opzioniJson);
        this.userHandle = trova(USER_ID, opzioniJson);
        byte[] dati = datiAutenticatore(true);
        byte[] clientData = clientData("webauthn.create", sfida);
        byte[] attestazione = unisci(new byte[] { (byte) 0xA3 }, testo("fmt"), testo("none"), testo("attStmt"),
                new byte[] { (byte) 0xA0 }, testo("authData"), bytes(dati));
        String id = B64.encodeToString(idCredenziale);
        return "{\"credenziale\":{\"id\":\"" + id + "\",\"rawId\":\"" + id + "\",\"type\":\"public-key\","
                + "\"response\":{\"clientDataJSON\":\"" + B64.encodeToString(clientData)
                + "\",\"attestationObject\":\"" + B64.encodeToString(attestazione) + "\",\"transports\":[]},"
                + "\"clientExtensionResults\":{}}}";
    }

    /**
     * @param firmaForzata se non è {@code null} sostituisce la firma valida (per provare firme illeggibili)
     * @return il corpo dell'accesso, dato il JSON delle opzioni del server
     */
    String accesso(String opzioniJson, byte[] firmaForzata) throws Exception {
        String sfida = trova(SFIDA, opzioniJson);
        contatore++;
        byte[] dati = datiAutenticatore(false);
        byte[] clientData = clientData("webauthn.get", sfida);
        byte[] firma = firmaForzata != null ? firmaForzata : firma(dati, clientData);
        String id = B64.encodeToString(idCredenziale);
        return "{\"credenziale\":{\"id\":\"" + id + "\",\"rawId\":\"" + id + "\",\"type\":\"public-key\","
                + "\"response\":{\"authenticatorData\":\"" + B64.encodeToString(dati)
                + "\",\"clientDataJSON\":\"" + B64.encodeToString(clientData)
                + "\",\"signature\":\"" + B64.encodeToString(firma)
                + "\",\"userHandle\":\"" + userHandle + "\"},\"clientExtensionResults\":{}}}";
    }

    private byte[] datiAutenticatore(boolean registrazione) {
        int flag = 0x01 | 0x04; // UP e UV
        if (backupIdoneo) {
            flag |= 0x08;
        }
        if (backupAttivo) {
            flag |= 0x10;
        }
        boolean conCredenziale = registrazione && !senzaDatiCredenziale;
        if (conCredenziale) {
            flag |= 0x40;
        }
        long c = registrazione ? 0 : contatore;
        byte[] base = unisci(hashRp, new byte[] { (byte) flag },
                new byte[] { (byte) (c >> 24), (byte) (c >> 16), (byte) (c >> 8), (byte) c });
        if (!conCredenziale) {
            return base;
        }
        return unisci(base, new byte[16], new byte[] { (byte) (idCredenziale.length >> 8), (byte) idCredenziale.length },
                idCredenziale, chiaveCose());
    }

    /** Chiave pubblica in formato COSE: {1:2, 3:-7, -1:1, -2:x, -3:y}. */
    private byte[] chiaveCose() {
        ECPublicKey pubblica = (ECPublicKey) chiavi.getPublic();
        return unisci(new byte[] { (byte) 0xA5, 0x01, 0x02, 0x03, 0x26, 0x20, 0x01, 0x21, 0x58, 0x20 },
                trentaduByte(pubblica.getW().getAffineX()),
                new byte[] { 0x22, 0x58, 0x20 }, trentaduByte(pubblica.getW().getAffineY()));
    }

    private byte[] firma(byte[] dati, byte[] clientData) throws Exception {
        Signature firma = Signature.getInstance("SHA256withECDSA");
        firma.initSign(chiavi.getPrivate());
        firma.update(dati);
        firma.update(MessageDigest.getInstance("SHA-256").digest(clientData));
        return firma.sign();
    }

    private byte[] clientData(String tipo, String sfida) {
        String json = "{\"type\":\"" + tipo + "\",\"challenge\":\"" + sfida + "\",\"origin\":\"" + ORIGINE + "\","
                + "\"crossOrigin\":" + daFrame + "}";
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private static String trova(Pattern modello, String json) {
        Matcher m = modello.matcher(json);
        if (!m.find()) {
            throw new IllegalStateException("Campo non trovato nelle opzioni: " + modello.pattern());
        }
        return m.group(1);
    }

    private static byte[] trentaduByte(BigInteger valore) {
        byte[] grezzo = valore.toByteArray();
        byte[] fisso = new byte[32];
        int da = Math.max(0, grezzo.length - 32);
        System.arraycopy(grezzo, da, fisso, 32 - (grezzo.length - da), grezzo.length - da);
        return fisso;
    }

    private static byte[] testo(String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        return unisci(new byte[] { (byte) (0x60 | b.length) }, b);
    }

    private static byte[] bytes(byte[] b) {
        byte[] intestazione = b.length < 24 ? new byte[] { (byte) (0x40 | b.length) }
                : b.length < 256 ? new byte[] { 0x58, (byte) b.length }
                : new byte[] { 0x59, (byte) (b.length >> 8), (byte) b.length };
        return unisci(intestazione, b);
    }

    private static byte[] unisci(byte[]... parti) {
        ByteArrayOutputStream uscita = new ByteArrayOutputStream();
        for (byte[] parte : parti) {
            uscita.writeBytes(parte);
        }
        return uscita.toByteArray();
    }
}
