package it.unina.picus.utenze.interno.dominio;

import java.text.Normalizer;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Nome o cognome di una persona scritto in un modulo: si salva ripulito (spazi ai lati tolti, spazi interni ridotti a
 * uno, forma Unicode composta) e con soli caratteri da nome. Lo usano il referente dell'OPT e il profilo
 * dell'operatore.
 */
public final class NomePersona {

    /** Spazi di ogni tipo, compreso quello non separabile che arriva copiando un nome da un documento. */
    private static final Pattern SPAZI = Pattern.compile("[\\s\\p{Z}]+");
    /** Una lettera di qualsiasi alfabeto, poi lettere, accenti, spazi, apostrofi, punti e trattini. */
    private static final Pattern CARATTERI_AMMESSI = Pattern.compile("\\p{L}[\\p{L}\\p{M} '’.\\-]*");

    private NomePersona() {
    }

    /**
     * Ripulisce un nome e ne annota l'errore, se c'è, senza mai riportare il valore inserito.
     *
     * @param valore testo inserito
     * @param campo campo del modulo a cui legare l'errore
     * @param seManca messaggio se il testo manca o è vuoto
     * @param massimo lunghezza massima dopo la pulizia
     * @param errori campi da correggere, a cui si aggiunge l'eventuale errore
     * @return testo ripulito, oppure {@code null} se manca
     */
    public static String pulisci(String valore, String campo, String seManca, int massimo, Map<String, String> errori) {
        if (valore == null || valore.isBlank()) {
            errori.put(campo, seManca);
            return null;
        }
        String testo = SPAZI.matcher(Normalizer.normalize(valore, Normalizer.Form.NFC)).replaceAll(" ").strip();
        if (testo.length() > massimo) {
            errori.put(campo, "Usa al massimo " + massimo + " caratteri");
        } else if (!CARATTERI_AMMESSI.matcher(testo).matches()) {
            errori.put(campo, "Usa solo lettere, spazi, apostrofi, punti e trattini");
        }
        return testo;
    }
}
