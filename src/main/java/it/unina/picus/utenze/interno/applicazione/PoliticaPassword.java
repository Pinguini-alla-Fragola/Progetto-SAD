package it.unina.picus.utenze.interno.applicazione;

import java.nio.charset.StandardCharsets;

/**
 * Regola concordata per le password: la stessa all'attivazione e al recupero, così una password accettata in un
 * caso non viene rifiutata nell'altro. Almeno 12 caratteri Unicode; al massimo 72 byte, il limite oltre il quale BCrypt
 * ignorerebbe il resto della password; non tra le password più comuni ({@link PasswordComuni}).
 */
final class PoliticaPassword {

    static final int LUNGHEZZA_MIN = 12;
    /** Oltre questo numero di byte BCrypt ignorerebbe il resto della password. */
    static final int LUNGHEZZA_MAX_BYTE = 72;

    private PoliticaPassword() {
    }

    /**
     * Controlla la password scelta dall'utente.
     *
     * @param password valore inserito, può essere nullo
     * @throws PasswordNonValidaException se manca, è troppo corta, supera i 72 byte o è troppo comune
     */
    static void verifica(String password) {
        if (password == null || password.isBlank()) {
            throw new PasswordNonValidaException("La password è obbligatoria.");
        }
        // Si contano i caratteri Unicode, non le unità UTF-16: un simbolo fuori dal piano base ne vale due.
        if (password.codePointCount(0, password.length()) < LUNGHEZZA_MIN) {
            throw new PasswordNonValidaException("La password deve contenere almeno " + LUNGHEZZA_MIN + " caratteri.");
        }
        // Un carattere vale almeno un byte: se i caratteri sono già troppi non serve convertire un testo enorme.
        if (password.length() > LUNGHEZZA_MAX_BYTE
                || password.getBytes(StandardCharsets.UTF_8).length > LUNGHEZZA_MAX_BYTE) {
            throw new PasswordNonValidaException("La password supera la lunghezza massima consentita di "
                    + LUNGHEZZA_MAX_BYTE + " byte.");
        }
        if (PasswordComuni.contiene(password)) {
            throw new PasswordNonValidaException("La password è troppo comune: scegline una meno prevedibile.");
        }
    }

    /**
     * Dice se una password digitata per accedere o per confermare l'identità va confrontata con l'hash: una
     * password vuota o oltre i 72 byte non può corrispondere a nessun hash BCrypt.
     *
     * @param password valore inserito, può essere nullo
     */
    static boolean confrontabile(String password) {
        return password != null && !password.isEmpty()
                && password.getBytes(StandardCharsets.UTF_8).length <= LUNGHEZZA_MAX_BYTE;
    }
}
