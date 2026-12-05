package it.unina.picus.utenze.interno.dominio;

import java.util.Locale;
import java.util.regex.Pattern;

/** Controllo di forma condiviso dagli ingressi che ricevono un indirizzo email. */
public final class FormatoEmail {

    /** Lunghezza massima dell'indirizzo accettata per un account. */
    public static final int LUNGHEZZA_MASSIMA = 254;
    private static final Pattern SPAZI_ASCII = Pattern.compile("\\s");

    private FormatoEmail() {
    }

    /**
     * Forma con cui si cerca un account per email: senza spazi ai lati e in minuscolo.
     *
     * @param email indirizzo digitato, può essere nullo
     * @return indirizzo normalizzato, oppure {@code null} se vuoto o più lungo del massimo
     */
    public static String chiave(String email) {
        if (email == null) {
            return null;
        }
        String chiave = email.strip().toLowerCase(Locale.ROOT);
        return chiave.isEmpty() || chiave.length() > LUNGHEZZA_MASSIMA ? null : chiave;
    }

    /**
     * Verifica in tempo lineare che ci siano una sola chiocciola e un punto interno al dominio,
     * rispettando il limite di lunghezza ed escludendo gli spazi ASCII.
     * Gli ingressi che richiedono un indirizzo SMTP applicano anche la validazione di Jakarta Mail.
     *
     * @param email indirizzo nella forma da controllare
     * @return se l'indirizzo rispetta la forma di base
     */
    public static boolean haFormatoBase(String email) {
        if (email == null || email.length() > LUNGHEZZA_MASSIMA) {
            return false;
        }
        int chiocciola = email.indexOf('@');
        if (chiocciola <= 0 || email.indexOf('@', chiocciola + 1) >= 0) {
            return false;
        }
        int punto = email.indexOf('.', chiocciola + 2);
        return punto >= 0 && punto < email.length() - 1 && !SPAZI_ASCII.matcher(email).find();
    }
}
