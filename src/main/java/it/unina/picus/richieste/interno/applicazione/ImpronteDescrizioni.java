package it.unina.picus.richieste.interno.applicazione;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import it.unina.picus.richieste.interno.dominio.ImprontaDescrizione;

/**
 * Calcola l'{@link ImprontaDescrizione} della descrizione originale di un invio (#257). È un HMAC-SHA256 di OPT,
 * riferimento di invio e descrizione, con la chiave {@code picus.oscuramento.chiave-impronte}: la chiave non sta nel
 * database, quindi dalle impronte salvate non si risale alla descrizione, e due invii con lo stesso testo hanno
 * impronte diverse.
 *
 * <p>Senza chiave configurata se ne genera una casuale all'avvio e il log lo segnala: le impronte valgono fino al
 * riavvio, dopo il quale il ritento di un invio precedente risulta in conflitto.</p>
 */
@Component
class ImpronteDescrizioni {
    private static final Logger LOG = LoggerFactory.getLogger(ImpronteDescrizioni.class);
    private static final String ALGORITMO = "HmacSHA256";
    private static final int CHIAVE_MINIMA = 32;
    private static final SecureRandom CASUALE = new SecureRandom();

    private final SecretKeySpec chiave;

    /**
     * Prepara il calcolo con la chiave configurata.
     *
     * @param chiave almeno 32 byte in UTF-8, oppure vuota per una chiave casuale valida fino al riavvio
     * @throws IllegalStateException se la chiave è più corta di 32 byte
     */
    ImpronteDescrizioni(@Value("${picus.oscuramento.chiave-impronte}") String chiave) {
        this.chiave = new SecretKeySpec(materiale(chiave), ALGORITMO);
        // Un algoritmo o una chiave non utilizzabili fermano l'avvio, non il primo invio.
        mac();
    }

    private static byte[] materiale(String chiave) {
        if (chiave.isBlank()) {
            LOG.warn("PICUS_OSCURAMENTO_CHIAVE_IMPRONTE non impostata: le impronte delle descrizioni usano una chiave "
                    + "casuale e un ritento dopo il riavvio risulta in conflitto. In esercizio impostare la chiave.");
            byte[] casuale = new byte[CHIAVE_MINIMA];
            CASUALE.nextBytes(casuale);
            return casuale;
        }
        byte[] materiale = chiave.getBytes(StandardCharsets.UTF_8);
        if (materiale.length < CHIAVE_MINIMA) {
            throw new IllegalStateException(
                    "PICUS_OSCURAMENTO_CHIAVE_IMPRONTE deve essere lunga almeno " + CHIAVE_MINIMA + " byte");
        }
        return materiale;
    }

    /**
     * Calcola l'impronta della descrizione di un invio, solo se un ritento può riusarne il riferimento.
     *
     * @param titolareId account della OPT
     * @param riferimentoInvio riferimento di invio, oppure {@code null}
     * @param descrizione descrizione normalizzata prima dell'oscuramento, oppure {@code null}
     * @return impronta, oppure {@code null} senza riferimento o senza descrizione
     */
    ImprontaDescrizione di(UUID titolareId, UUID riferimentoInvio, String descrizione) {
        if (riferimentoInvio == null || descrizione == null) {
            return null;
        }
        Mac mac = mac();
        // OPT e riferimento hanno lunghezza fissa: la descrizione che segue non può spostarne i confini.
        mac.update(ByteBuffer.allocate(4 * Long.BYTES)
                .putLong(titolareId.getMostSignificantBits()).putLong(titolareId.getLeastSignificantBits())
                .putLong(riferimentoInvio.getMostSignificantBits()).putLong(riferimentoInvio.getLeastSignificantBits())
                .array());
        return new ImprontaDescrizione(mac.doFinal(descrizione.getBytes(StandardCharsets.UTF_8)));
    }

    private Mac mac() {
        try {
            Mac mac = Mac.getInstance(ALGORITMO);
            mac.init(chiave);
            return mac;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 non disponibile", e);
        }
    }
}
