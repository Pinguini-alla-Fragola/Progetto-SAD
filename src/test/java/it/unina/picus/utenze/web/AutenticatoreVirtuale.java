package it.unina.picus.utenze.web;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.json.JsonMapper;

/*Autenticatore WebAuthn virtuale per i test di regressione delle passkey (#318): fa la parte del dispositivo
    e del browser, come l'autenticatore virtuale degli strumenti per sviluppatori di Chrome.
    Crea una credenziale rilevabile ES256 (P-256) con attestazione {@code none}, come le passkey dei
    dispositivi comuni, e firma le sfide di accesso. Le risposte hanno il formato di
    {@code PublicKeyCredential.toJSON()} del browser, quindi passano dalla libreria WebAuthn del server senza
    scorciatoie. La chiave privata resta in memoria in questo oggetto: il server riceve solo la chiave pubblica
    le firme.
    Per i test negativi l'autenticatore si può configurare come un dispositivo che non verifica l'utente, che
    firma per un'altra origine o un altro dominio, che altera la firma o ne invia una illeggibile, che presenta lo
    user handle di un altro account, che parte da un frame di un'altra origine o che registra senza i dati della
    credenziale. {@link #clona()} produce una copia con la stessa chiave e lo stesso contatore, come una passkey
    copiata. I flag di backup BE e BS si alzano con {@link #conBackup(boolean, boolean)}, come per una passkey
    sincronizzata.
    Il contatore delle firme parte da 0 alla registrazione e aumenta di uno a ogni accesso, come una chiave di
    sicurezza: così il server può riconoscere una copia che resta indietro.
 */
final class AutenticatoreVirtuale {

    /** Flag dei dati dell'autenticatore (WebAuthn §6.1). */
    private static final int UP = 0x01;
    private static final int UV = 0x04;
    private static final int BE = 0x08;
    private static final int BS = 0x10;
    private static final int AT = 0x40;
    /** Identificativo COSE dell'algoritmo ES256. */
    private static final int ES256 = -7;
    private static final byte[] AAGUID = new byte[16];
    private static final SecureRandom CASUALE = new SecureRandom();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final String origine;
    private final KeyPair chiavi;
    private final byte[] credentialId;
    private boolean verificaUtente = true;
    private boolean firmaAlterata;
    private String origineDichiarata;
    private String rpIdDichiarato;
    private byte[] userHandleDichiarato;
    private byte[] firmaSostituita;
    private boolean backupIdoneo;
    private boolean backupAttivo;
    private boolean daFrame;
    private boolean senzaDatiCredenziale;
    private byte[] userHandle;
    private long contatore;

    /*Nuovo autenticatore con una chiave appena generata.
    @param origine origine del sito da cui parte la cerimonia, come la vede il browser
     */
    AutenticatoreVirtuale(String origine) {
        this(origine, nuoveChiavi(), casuali(32));
    }

    private AutenticatoreVirtuale(String origine, KeyPair chiavi, byte[] credentialId) {
        this.origine = origine;
        this.chiavi = chiavi;
        this.credentialId = credentialId;
    }

    // ------------------------------------------------------------------ configurazione

    /**
     * Dispositivo che conferma la presenza ma non verifica l'utente (niente impronta, volto o PIN).
     *
     * @return questo autenticatore
     */
    AutenticatoreVirtuale senzaVerificaUtente() {
        verificaUtente = false;
        return this;
    }

    /**
     * La firma dell'accesso viene alterata dopo il calcolo.
     *
     * @return questo autenticatore
     */
    AutenticatoreVirtuale conFirmaAlterata() {
        firmaAlterata = true;
        return this;
    }

    /**
     * Il browser dichiara un'altra origine, come una pagina di phishing che inoltra la sfida.
     *
     * @param altra origine dichiarata nei dati del client
     * @return questo autenticatore
     */
    AutenticatoreVirtuale perOrigine(String altra) {
        origineDichiarata = altra;
        return this;
    }

    /**
     * La credenziale viene creata o usata per un altro dominio (hash dell'rp-id diverso).
     *
     * @param altro dominio usato al posto di quello indicato dal server
     * @return questo autenticatore
     */
    AutenticatoreVirtuale perDominio(String altro) {
        rpIdDichiarato = altro;
        return this;
    }

    /**
     * Nell'accesso presenta lo user handle indicato invece del proprio.
     *
     * @param altro user handle in base64url
     * @return questo autenticatore
     */
    AutenticatoreVirtuale conUserHandle(String altro) {
        userHandleDichiarato = Base64.getUrlDecoder().decode(altro);
        return this;
    }

    /**
     * Nell'accesso invia questi byte al posto della firma, per esempio una firma vuota o illeggibile.
     *
     * @param firma byte inviati come firma
     * @return questo autenticatore
     */
    AutenticatoreVirtuale conFirma(byte[] firma) {
        firmaSostituita = firma.clone();
        return this;
    }

    /**
     * Flag di backup dichiarati nei dati dell'autenticatore: BE (passkey sincronizzabile) e BS (passkey già
     * sincronizzata). Si possono cambiare tra registrazione e accesso, come quando il dispositivo salva la
     * passkey nel proprio cloud.
     *
     * @param idoneo flag BE
     * @param attivo flag BS
     * @return questo autenticatore
     */
    AutenticatoreVirtuale conBackup(boolean idoneo, boolean attivo) {
        backupIdoneo = idoneo;
        backupAttivo = attivo;
        return this;
    }

    /**
     * Il browser dichiara una cerimonia partita da un frame di un'altra origine ({@code crossOrigin} vero, con
     * {@code topOrigin}).
     *
     * @return questo autenticatore
     */
    AutenticatoreVirtuale daFrameDiAltraOrigine() {
        daFrame = true;
        return this;
    }

    /**
     * La registrazione non porta i dati della credenziale: flag AT assente, senza identificativo né chiave
     * pubblica.
     *
     * @return questo autenticatore
     */
    AutenticatoreVirtuale senzaDatiCredenziale() {
        senzaDatiCredenziale = true;
        return this;
    }

    /**
     * Copia con la stessa chiave privata, lo stesso user handle e lo stesso contatore, come una passkey clonata.
     *
     * @return copia indipendente
     */
    AutenticatoreVirtuale clona() {
        AutenticatoreVirtuale copia = new AutenticatoreVirtuale(origine, chiavi, credentialId.clone());
        copia.userHandle = userHandle == null ? null : userHandle.clone();
        copia.contatore = contatore;
        return copia;
    }

    // ------------------------------------------------------------------ dati pubblici

    /** @return identificativo della credenziale in base64url, come lo salva il server */
    String credentialId() {
        return b64(credentialId);
    }

    /** @return chiave pubblica in formato COSE e base64url, come la salva il server */
    String chiavePubblicaCose() {
        return b64(chiavePubblica());
    }

    /** @return chiave privata codificata (PKCS#8) in base64url, per verificare che non esca dall'autenticatore */
    String chiavePrivataCodificata() {
        return b64(chiavi.getPrivate().getEncoded());
    }

    /** @return user handle ricevuto alla registrazione, in base64url, oppure {@code null} */
    String userHandle() {
        return userHandle == null ? null : b64(userHandle);
    }

    /** @return contatore delle firme corrente */
    long contatore() {
        return contatore;
    }

    // ------------------------------------------------------------------ cerimonie

    /*Registrazione: risponde alle opzioni di {@code navigator.credentials.create}
     @param opzioni risposta del server, {@code {"publicKey": {...}}}
     @return corpo da inviare alla conferma, {@code {"credenziale": {...}}}
     */
    String crea(String opzioni) {
        String rpId = JsonPath.read(opzioni, "$.publicKey.rp.id");
        String challenge = JsonPath.read(opzioni, "$.publicKey.challenge");
        userHandle = Base64.getUrlDecoder().decode((String) JsonPath.read(opzioni, "$.publicKey.user.id"));
        List<Integer> algoritmi = JsonPath.read(opzioni, "$.publicKey.pubKeyCredParams[*].alg");
        if (!algoritmi.contains(ES256)) {
            throw new IllegalStateException("il server non accetta ES256: l'autenticatore non può creare la passkey");
        }
        contatore = 0;

        byte[] clientData = clientData("webauthn.create", challenge);
        ByteArrayOutputStream datiCredenziale = new ByteArrayOutputStream();
        datiCredenziale.writeBytes(AAGUID);
        datiCredenziale.writeBytes(ByteBuffer.allocate(2).putShort((short) credentialId.length).array());
        datiCredenziale.writeBytes(credentialId);
        datiCredenziale.writeBytes(chiavePubblica());
        byte[] authData = senzaDatiCredenziale
            ? datiAutenticatore(rpId, flag(), new byte[0])
            : datiAutenticatore(rpId, flag() | AT, datiCredenziale.toByteArray());

        Cbor attestazione = new Cbor().mappa(3)
            .testo("fmt").testo("none")
            .testo("attStmt").mappa(0)
            .testo("authData").byteString(authData);

        Map<String, Object> risposta = new LinkedHashMap<>();
        risposta.put("clientDataJSON", b64(clientData));
        risposta.put("attestationObject", b64(attestazione.byteArray()));
        risposta.put("transports", List.of("internal"));
        return credenziale(risposta);
    }

    /**
     * Accesso: firma la sfida di {@code navigator.credentials.get} con la passkey rilevabile.
     *
     * @param opzioni risposta del server, {@code {"publicKey": {...}}}
     * @return corpo da inviare all'accesso, {@code {"credenziale": {...}}}
     */
    String firma(String opzioni) {
        String rpId = JsonPath.read(opzioni, "$.publicKey.rpId");
        String challenge = JsonPath.read(opzioni, "$.publicKey.challenge");
        contatore++;

        byte[] clientData = clientData("webauthn.get", challenge);
        byte[] authData = datiAutenticatore(rpId, flag(), new byte[0]);
        byte[] firma = firmaSostituita != null
            ? firmaSostituita.clone()
            : firmaEs256(concatena(authData, sha256(clientData)));
        if (firmaAlterata) {
            firma[firma.length - 1] ^= 0x01;
        }

        Map<String, Object> risposta = new LinkedHashMap<>();
        risposta.put("clientDataJSON", b64(clientData));
        risposta.put("authenticatorData", b64(authData));
        risposta.put("signature", b64(firma));
        byte[] handle = userHandleDichiarato != null ? userHandleDichiarato : userHandle;
        if (handle != null) {
            risposta.put("userHandle", b64(handle));
        }
        return credenziale(risposta);
    }

    // ------------------------------------------------------------------ supporto

    private String credenziale(Map<String, Object> risposta) {
        Map<String, Object> credenziale = new LinkedHashMap<>();
        credenziale.put("id", credentialId());
        credenziale.put("rawId", credentialId());
        credenziale.put("type", "public-key");
        credenziale.put("response", risposta);
        credenziale.put("clientExtensionResults", Map.of());
        credenziale.put("authenticatorAttachment", "platform");
        return JSON.writeValueAsString(Map.of("credenziale", credenziale));
    }

    private int flag() {
        return UP | (verificaUtente ? UV : 0) | (backupIdoneo ? BE : 0) | (backupAttivo ? BS : 0);
    }

    private byte[] clientData(String tipo, String challenge) {
        Map<String, Object> dati = new LinkedHashMap<>();
        dati.put("type", tipo);
        dati.put("challenge", challenge);
        dati.put("origin", origineDichiarata != null ? origineDichiarata : origine);
        dati.put("crossOrigin", daFrame);
        if (daFrame) {
            dati.put("topOrigin", "https://sito-ospite.example");
        }
        return JSON.writeValueAsString(dati).getBytes(StandardCharsets.UTF_8);
    }

    private byte[] datiAutenticatore(String rpId, int flag, byte[] estensione) {
        String dominio = rpIdDichiarato != null ? rpIdDichiarato : rpId;
        ByteArrayOutputStream dati = new ByteArrayOutputStream();
        dati.writeBytes(sha256(dominio.getBytes(StandardCharsets.UTF_8)));
        dati.write(flag);
        dati.writeBytes(ByteBuffer.allocate(4).putInt((int) contatore).array());
        dati.writeBytes(estensione);
        return dati.toByteArray();
    }

    /** Chiave pubblica EC2 in COSE: kty 2, alg -7, crv 1 (P-256), coordinate x e y da 32 byte. */
    private byte[] chiavePubblica() {
        ECPublicKey pubblica = (ECPublicKey) chiavi.getPublic();
        return new Cbor().mappa(5)
            .intero(1).intero(2)
            .intero(3).intero(ES256)
            .intero(-1).intero(1)
            .intero(-2).byteString(coordinata(pubblica.getW().getAffineX()))
            .intero(-3).byteString(coordinata(pubblica.getW().getAffineY()))
            .byteArray();
    }

    private byte[] firmaEs256(byte[] dati) {
        try {
            Signature firma = Signature.getInstance("SHA256withECDSA");
            firma.initSign(chiavi.getPrivate());
            firma.update(dati);
            return firma.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static KeyPair nuoveChiavi() {
        try {
            KeyPairGenerator generatore = KeyPairGenerator.getInstance("EC");
            generatore.initialize(new ECGenParameterSpec("secp256r1"), CASUALE);
            return generatore.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] coordinata(BigInteger valore) {
        byte[] grezzi = valore.toByteArray();
        byte[] fissi = new byte[32];
        int da = Math.max(0, grezzi.length - 32);
        int lunghezza = grezzi.length - da;
        System.arraycopy(grezzi, da, fissi, 32 - lunghezza, lunghezza);
        return fissi;
    }

    private static byte[] sha256(byte[] dati) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(dati);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] concatena(byte[] primo, byte[] secondo) {
        byte[] tutto = Arrays.copyOf(primo, primo.length + secondo.length);
        System.arraycopy(secondo, 0, tutto, primo.length, secondo.length);
        return tutto;
    }

    private static byte[] casuali(int lunghezza) {
        byte[] valore = new byte[lunghezza];
        CASUALE.nextBytes(valore);
        return valore;
    }

    private static String b64(byte[] valore) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(valore);
    }

    /** Codifica CBOR minima (RFC 8949) per le strutture CTAP2: interi, testi, byte e mappe. */
    private static final class Cbor {

        private final ByteArrayOutputStream uscita = new ByteArrayOutputStream();

        Cbor intero(long valore) {
            return valore >= 0 ? intestazione(0, valore) : intestazione(1, -1 - valore);
        }

        Cbor testo(String valore) {
            byte[] byteUtf8 = valore.getBytes(StandardCharsets.UTF_8);
            intestazione(3, byteUtf8.length);
            uscita.writeBytes(byteUtf8);
            return this;
        }

        Cbor byteString(byte[] valore) {
            intestazione(2, valore.length);
            uscita.writeBytes(valore);
            return this;
        }

        Cbor mappa(int coppie) {
            return intestazione(5, coppie);
        }

        byte[] byteArray() {
            return uscita.toByteArray();
        }

        private Cbor intestazione(int tipo, long lunghezza) {
            int maggiore = tipo << 5;
            if (lunghezza < 24) {
                uscita.write(maggiore | (int) lunghezza);
            } else if (lunghezza < 0x100) {
                uscita.write(maggiore | 24);
                uscita.write((int) lunghezza);
            } else if (lunghezza < 0x10000) {
                uscita.write(maggiore | 25);
                uscita.writeBytes(ByteBuffer.allocate(2).putShort((short) lunghezza).array());
            } else {
                uscita.write(maggiore | 26);
                uscita.writeBytes(ByteBuffer.allocate(4).putInt((int) lunghezza).array());
            }
            return this;
        }
    }
}
