package it.unina.picus.utenze.web;

import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Password delle impostazioni del Banco, letta all'avvio da {@code PICUS_IMPOSTAZIONI_PASSWORD}. Il valore non sta mai
 * nel codice né nel database: all'avvio se ne conserva solo l'impronta BCrypt, con cui si confrontano i tentativi.
 *
 * <p>Senza la variabile, o con la variabile vuota, la protezione delle impostazioni resta spenta e l'avvio lo segnala
 * nel log. Una password fatta solo di spazi, troppo corta o oltre i 72 byte UTF-8 che BCrypt considera ferma l'avvio,
 * come le altre configurazioni non valide.</p>
 */
@Component
class PasswordImpostazioni {
    private static final Logger LOG = LoggerFactory.getLogger(PasswordImpostazioni.class);

    static final int LUNGHEZZA_MIN = 12;
    /** Oltre questo numero di byte BCrypt ignorerebbe il resto della password. */
    static final int LUNGHEZZA_MAX_BYTE = 72;

    private final PasswordEncoder encoder;
    private final String impronta;

    PasswordImpostazioni(PasswordEncoder encoder,
            @Value("${picus.utenze.impostazioni-banco.password}") String password) {
        this.encoder = encoder;
        if (password.isEmpty()) {
            LOG.warn("PICUS_IMPOSTAZIONI_PASSWORD non impostata: le impostazioni del Banco si aprono senza password. "
                    + "In esercizio impostare la password delle impostazioni.");
            this.impronta = null;
            return;
        }
        if (password.isBlank()) {
            throw new IllegalStateException("PICUS_IMPOSTAZIONI_PASSWORD non può contenere solo spazi");
        }
        if (password.codePointCount(0, password.length()) < LUNGHEZZA_MIN) {
            throw new IllegalStateException(
                    "PICUS_IMPOSTAZIONI_PASSWORD deve contenere almeno " + LUNGHEZZA_MIN + " caratteri");
        }
        if (troppoLunga(password)) {
            throw new IllegalStateException(
                    "PICUS_IMPOSTAZIONI_PASSWORD non può superare " + LUNGHEZZA_MAX_BYTE + " byte in UTF-8");
        }
        this.impronta = encoder.encode(password);
    }

    /** La protezione delle impostazioni è attiva solo con la password configurata. */
    boolean configurata() {
        return impronta != null;
    }

    /**
     * Confronta un tentativo con la password configurata.
     *
     * @param tentativo password digitata, può essere nulla
     * @return {@code true} solo se la password è configurata e il tentativo coincide
     */
    boolean corrisponde(String tentativo) {
        if (impronta == null || tentativo == null || tentativo.isEmpty() || troppoLunga(tentativo)) {
            return false;
        }
        return encoder.matches(tentativo, impronta);
    }

    private static boolean troppoLunga(String password) {
        // Un carattere vale almeno un byte: se i caratteri sono già troppi non serve convertire un testo enorme.
        return password.length() > LUNGHEZZA_MAX_BYTE
                || password.getBytes(StandardCharsets.UTF_8).length > LUNGHEZZA_MAX_BYTE;
    }
}
