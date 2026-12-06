package it.unina.picus.utenze.interno.dominio;

import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.regex.Pattern;

/** Iniziali del nome di un account, mostrate nel cerchio del menu dell'account. */
public final class InizialiAccount {

    /** Segno mostrato quando il nome non contiene lettere né cifre. */
    public static final String SENZA_INIZIALI = "?";

    private static final Pattern SPAZI = Pattern.compile("\\s+");

    private InizialiAccount() {
    }

    /**
     * Iniziale della prima e dell'ultima parola del nome, oppure dell'unica parola. L'iniziale di una parola è la sua
     * prima lettera o cifra: «Caritas – Napoli» dà «CN», «Banco (Napoli)» dà «BN».
     *
     * @param nome nome visualizzato dell'account
     * @return una o due iniziali maiuscole, oppure {@value #SENZA_INIZIALI}
     */
    public static String di(String nome) {
        List<Integer> iniziali = SPAZI.splitAsStream(nome == null ? "" : nome)
                .map(InizialiAccount::iniziale)
                .filter(OptionalInt::isPresent)
                .map(OptionalInt::getAsInt)
                .toList();
        if (iniziali.isEmpty()) {
            return SENZA_INIZIALI;
        }
        String prima = Character.toString(iniziali.getFirst());
        String ultima = iniziali.size() > 1 ? Character.toString(iniziali.getLast()) : "";
        return (prima + ultima).toUpperCase(Locale.ITALIAN);
    }

    private static OptionalInt iniziale(String parola) {
        return parola.codePoints().filter(Character::isLetterOrDigit).findFirst();
    }
}
