package it.unina.picus.utenze.interno.dominio;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Dati che l'OPT scrive nel proprio profilo, oltre alla sede: il referente, già ripulito.
 *
 * @param referente persona di riferimento, oppure {@code null} se l'OPT lascia vuoti i suoi campi
 */
public record DatiProfiloOpt(ReferenteOpt referente) {

    /**
     * Ripulisce e controlla i campi del referente insieme, così il modulo mostra tutti gli errori al primo invio.
     *
     * @param nome nome del referente
     * @param cognome cognome del referente
     * @param telefono telefono del referente, facoltativo
     * @param email email per gli avvisi, facoltativa
     * @return dati ripuliti
     * @throws ProfiloNonValidoException se un campo non è valido
     */
    public static DatiProfiloOpt da(String nome, String cognome, String telefono, String email) {
        Map<String, String> errori = new LinkedHashMap<>();
        ReferenteOpt referente = ReferenteOpt.leggi(nome, cognome, telefono, email, errori).orElse(null);
        if (!errori.isEmpty()) {
            throw new ProfiloNonValidoException(errori);
        }
        return new DatiProfiloOpt(referente);
    }
}
