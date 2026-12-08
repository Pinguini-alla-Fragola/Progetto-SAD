package it.unina.picus.utenze.interno.dominio;

import java.util.regex.Pattern;

/**
 * Forma del codice fiscale di un operatore: sedici lettere o cifre. Il carattere di controllo finale non si verifica,
 * così un codice scritto male si corregge poi nella scheda senza bloccare la creazione dell'account.
 */
public final class CodiceFiscale {

    /** Numero di caratteri di un codice fiscale di persona. */
    public static final int LUNGHEZZA = 16;
    private static final Pattern FORMA = Pattern.compile("^[A-Z0-9]{" + LUNGHEZZA + "}$");
    private static final Pattern CARATTERI = Pattern.compile("^[A-Z0-9]*$");

    private CodiceFiscale() {
    }

    /**
     * Indica se il codice ha sedici caratteri, tutti lettere maiuscole o cifre.
     *
     * @param codice codice già in maiuscolo e senza spazi
     * @return vero se la forma è giusta
     */
    public static boolean valido(String codice) {
        return codice != null && FORMA.matcher(codice).matches();
    }

    /**
     * Spiega che cosa correggere in un codice dalla forma sbagliata: i caratteri non ammessi prima della lunghezza.
     *
     * @param codice codice già in maiuscolo e senza spazi, non valido
     * @return messaggio per il campo del modulo
     */
    public static String errore(String codice) {
        if (codice == null || codice.isEmpty()) {
            return "Inserisci il codice fiscale";
        }
        if (!CARATTERI.matcher(codice).matches()) {
            return "Usa solo lettere e numeri";
        }
        return "Servono " + LUNGHEZZA + " caratteri tra lettere e numeri: ne hai scritti " + codice.length();
    }
}
