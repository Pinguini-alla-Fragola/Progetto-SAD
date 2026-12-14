package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Pseudonimi degli operatori per gli assistenti: «Operatore 7F3A2C», ricavato con un HMAC dell'account e una chiave
 * che resta nel server. Lo stesso account ha sempre lo stesso pseudonimo, così l'assistente può dire «l'Operatore
 * 7F3A2C non ha risposto», ma solo PICUS sa chi è: il nome vero si vede aprendo la pagina in PICUS.
 */
@Component
class Pseudonimi {

    private static final Logger LOG = LoggerFactory.getLogger(Pseudonimi.class);
    private static final String ALGORITMO = "HmacSHA256";
    private static final HexFormat ESADECIMALE = HexFormat.of().withUpperCase();
    /** Generatore della chiave quando non è configurata, uno per tutto il processo. */
    private static final SecureRandom CASUALE = new SecureRandom();
    /** Cifre esadecimali dello pseudonimo. */
    static final int CIFRE = 6;

    private final SecretKeySpec chiave;

    Pseudonimi(@Value("${picus.agenti.chiave-pseudonimi:}") String configurata) {
        byte[] byteChiave;
        if (configurata == null || configurata.isBlank()) {
            byteChiave = new byte[32];
            CASUALE.nextBytes(byteChiave);
            LOG.warn("Chiave degli pseudonimi degli assistenti non impostata: ne uso una nuova, gli pseudonimi degli "
                    + "operatori cambiano a ogni avvio (picus.agenti.chiave-pseudonimi).");
        } else {
            byteChiave = configurata.strip().getBytes(StandardCharsets.UTF_8);
            if (byteChiave.length < 32) {
                throw new IllegalArgumentException("La chiave degli pseudonimi richiede almeno 32 byte");
            }
        }
        this.chiave = new SecretKeySpec(byteChiave, ALGORITMO);
    }

    /**
     * @param accountId account dell'operatore
     * @return pseudonimo stabile, per esempio «Operatore 7F3A2C»
     */
    String operatore(UUID accountId) {
        return "Operatore " + codice(accountId);
    }

    /**
     * @param accountId account dell'operatore
     * @param lettore account per cui l'assistente legge
     * @return pseudonimo stabile per quel lettore e diverso per un altro: due assistenti di account diversi non
     *         possono confrontare gli pseudonimi per riconoscere lo stesso operatore
     */
    String operatore(UUID accountId, UUID lettore) {
        return "Operatore " + codice(accountId, lettore);
    }

    /**
     * @param accountId account
     * @return sei cifre esadecimali maiuscole: con qualche centinaio di operatori due pseudonimi uguali sono molto
     *         improbabili
     */
    String codice(UUID accountId) {
        return codice(accountId, null);
    }

    /**
     * @param accountId account
     * @param lettore account per cui l'assistente legge; {@code null} per uno pseudonimo uguale per tutti
     * @return sei cifre esadecimali maiuscole
     */
    String codice(UUID accountId, UUID lettore) {
        try {
            Mac mac = Mac.getInstance(ALGORITMO);
            mac.init(chiave);
            ByteBuffer dati = ByteBuffer.allocate(lettore == null ? 16 : 32)
                    .putLong(accountId.getMostSignificantBits()).putLong(accountId.getLeastSignificantBits());
            if (lettore != null) {
                dati.putLong(lettore.getMostSignificantBits()).putLong(lettore.getLeastSignificantBits());
            }
            byte[] impronta = mac.doFinal(dati.array());
            return ESADECIMALE.formatHex(impronta, 0, CIFRE / 2);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC non disponibile", e);
        }
    }
}
