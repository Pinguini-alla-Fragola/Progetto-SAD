package it.unina.picus.app;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ricava un nome di file sicuro dall'intestazione Content-Disposition di PICUS. */
final class NomeFile {

    static final String PREDEFINITO = "file-picus";

    private static final Pattern ESTESO =
            Pattern.compile("filename\\*\\s*=\\s*UTF-8''([^;]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEMPLICE =
            Pattern.compile("filename\\s*=\\s*(\"([^\"]*)\"|[^;]+)", Pattern.CASE_INSENSITIVE);
    private static final int LUNGHEZZA_MASSIMA = 120;

    private NomeFile() {
    }

    static String da(String contentDisposition, String ultimoSegmento) {
        String nome = null;
        if (contentDisposition != null) {
            nome = esteso(contentDisposition);
            if (nome == null) {
                nome = semplice(contentDisposition);
            }
        }
        if (nome == null || nome.trim().isEmpty()) {
            nome = ultimoSegmento;
        }
        return pulito(nome);
    }

    private static String esteso(String intestazione) {
        Matcher m = ESTESO.matcher(intestazione);
        if (!m.find()) {
            return null;
        }
        try {
            // RFC 5987 codifica lo spazio come %20: il + resta un +.
            return URLDecoder.decode(m.group(1).trim().replace("+", "%2B"), "UTF-8");
        } catch (IllegalArgumentException | UnsupportedEncodingException e) {
            return null;
        }
    }

    private static String semplice(String intestazione) {
        Matcher m = SEMPLICE.matcher(intestazione);
        if (!m.find()) {
            return null;
        }
        String valore = m.group(2) != null ? m.group(2) : m.group(1).trim();
        // Una parola codificata (=?UTF-8?...?=) non è un nome leggibile.
        return valore.startsWith("=?") ? null : valore;
    }

    static String pulito(String nome) {
        if (nome == null) {
            return PREDEFINITO;
        }
        String risultato = nome.replaceAll("[\\p{Cntrl}/\\\\:*?\"<>|]", "_").trim();
        while (risultato.startsWith(".")) {
            risultato = risultato.substring(1);
        }
        if (risultato.isEmpty()) {
            return PREDEFINITO;
        }
        if (risultato.length() > LUNGHEZZA_MASSIMA) {
            int punto = risultato.lastIndexOf('.');
            String estensione = punto > 0 && risultato.length() - punto <= 10
                    ? risultato.substring(punto).toLowerCase(Locale.ROOT)
                    : "";
            risultato = risultato.substring(0, LUNGHEZZA_MASSIMA - estensione.length()) + estensione;
        }
        return risultato;
    }
}
