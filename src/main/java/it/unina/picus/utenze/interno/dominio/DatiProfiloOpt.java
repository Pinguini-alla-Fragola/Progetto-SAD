package it.unina.picus.utenze.interno.dominio;

import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import it.unina.picus.shared.Testo;
import it.unina.picus.shared.Testo.Impaginazione;

/**
 * Dati che l'OPT scrive nel proprio profilo, oltre alla sede: orari di apertura e referente, già ripuliti.
 *
 * @param orariApertura orari in testo libero, oppure {@code null} se non indicati
 * @param referente persona di riferimento, oppure {@code null} se l'OPT lascia vuoti i suoi campi
 */
public record DatiProfiloOpt(String orariApertura, ReferenteOpt referente) {

    /** Campo del modulo con gli orari, usato anche negli errori. */
    public static final String CAMPO_ORARI = "orariApertura";
    /** Lunghezza massima degli orari, la stessa della colonna. */
    public static final int LUNGHEZZA_MASSIMA_ORARI = 120;

    private static final Pattern SPAZI = Pattern.compile("[\\s\\p{Z}]+");

    /**
     * Ripulisce e controlla orari e referente insieme, così il modulo mostra tutti gli errori al primo invio.
     *
     * @param orari orari di apertura, facoltativi
     * @param nome nome del referente
     * @param cognome cognome del referente
     * @param telefono telefono del referente, facoltativo
     * @param email email per gli avvisi, facoltativa
     * @return dati ripuliti
     * @throws ProfiloNonValidoException se un campo non è valido
     */
    public static DatiProfiloOpt da(String orari, String nome, String cognome, String telefono, String email) {
        Map<String, String> errori = new LinkedHashMap<>();
        String orariPuliti = orari(orari, errori);
        ReferenteOpt referente = ReferenteOpt.leggi(nome, cognome, telefono, email, errori).orElse(null);
        if (!errori.isEmpty()) {
            throw new ProfiloNonValidoException(errori);
        }
        return new DatiProfiloOpt(orariPuliti, referente);
    }

    private static String orari(String valore, Map<String, String> errori) {
        if (valore == null || valore.isBlank()) {
            return null;
        }
        String testo = SPAZI.matcher(Normalizer.normalize(valore, Normalizer.Form.NFC)).replaceAll(" ").strip();
        if (testo.length() > LUNGHEZZA_MASSIMA_ORARI) {
            errori.put(CAMPO_ORARI, "Usa al massimo " + LUNGHEZZA_MASSIMA_ORARI + " caratteri");
        } else if (Testo.contieneCaratteriDiControllo(testo, Impaginazione.VIETATA) || testo.indexOf('<') >= 0) {
            errori.put(CAMPO_ORARI, "Scrivi gli orari come testo semplice");
        }
        return testo;
    }
}
