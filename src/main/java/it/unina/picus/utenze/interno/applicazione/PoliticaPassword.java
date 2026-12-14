package it.unina.picus.utenze.interno.applicazione;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Regola concordata per le password: la stessa all'attivazione e al recupero, così una password accettata in un
 * caso non viene rifiutata nell'altro. Almeno 12 caratteri Unicode; al massimo 72 byte, il limite oltre il quale BCrypt
 * ignorerebbe il resto della password; non tra le password più comuni ({@link PasswordComuni}); senza le parole del
 * contesto, cioè la parte dell'email prima della chiocciola, il nome dell'account e i nomi del servizio.
 */
final class PoliticaPassword {

    static final int LUNGHEZZA_MIN = 12;
    /** Oltre questo numero di byte BCrypt ignorerebbe il resto della password. */
    static final int LUNGHEZZA_MAX_BYTE = 72;
    /** Parole più corte non bastano a rendere prevedibile una password e darebbero rifiuti per caso. */
    static final int LUNGHEZZA_MIN_PAROLA = 4;
    static final String MESSAGGIO_CONTESTO =
            "La password non deve contenere il tuo nome, il tuo indirizzo email o il nome del servizio.";

    private static final List<String> TERMINI_DEL_SERVIZIO = List.of("picus", "banco", "alimentare");
    private static final Pattern SEPARATORI = Pattern.compile("[^\\p{L}\\p{N}]+");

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
     * Controlla la password scelta per un account: la regola di {@link #verifica(String)} più le parole del contesto,
     * senza distinguere maiuscole e minuscole.
     *
     * @param password valore inserito, può essere nullo
     * @param email email dell'account
     * @param nome nome dell'account, può essere nullo
     * @throws PasswordNonValidaException se la password non rispetta la regola o contiene una parola del contesto
     */
    static void verifica(String password, String email, String nome) {
        verifica(password);
        String minuscola = password.toLowerCase(Locale.ROOT);
        if (paroleDelContesto(email, nome).stream().anyMatch(minuscola::contains)) {
            throw new PasswordNonValidaException(MESSAGGIO_CONTESTO);
        }
    }

    /** La parte locale dell'email intera e divisa ai separatori, le parole del nome e i termini del servizio. */
    private static List<String> paroleDelContesto(String email, String nome) {
        List<String> parole = new ArrayList<>(TERMINI_DEL_SERVIZIO);
        String locale = email == null ? "" : email.toLowerCase(Locale.ROOT);
        int chiocciola = locale.indexOf('@');
        locale = chiocciola < 0 ? locale : locale.substring(0, chiocciola);
        aggiungi(parole, locale);
        aggiungi(parole, SEPARATORI.split(locale));
        aggiungi(parole, SEPARATORI.split(nome == null ? "" : nome.toLowerCase(Locale.ROOT)));
        return parole;
    }

    private static void aggiungi(List<String> parole, String... candidate) {
        for (String parola : candidate) {
            if (parola.codePointCount(0, parola.length()) >= LUNGHEZZA_MIN_PAROLA) {
                parole.add(parola);
            }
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
