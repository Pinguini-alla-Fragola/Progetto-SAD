package it.unina.picus.richieste.web;

import java.util.EnumSet;
import java.util.Set;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/**
 * Legge l'intestazione {@code If-Match} dei comandi sulla pratica: il browser vi scrive lo stato che mostrava, ad
 * esempio {@code "IN_PROGRAMMAZIONE"}. Senza intestazione, o con {@code *}, il comando vale sulla pratica com'è.
 * {@code If-Match} usa il confronto forte su valori opachi (RFC 9110, §13.1.1): i tag deboli ({@code W/"…"}) e i tag
 * forti che non sono uno stato della richiesta non corrispondono mai, e il comando vale solo se la pratica è in uno
 * degli stati indicati dai tag forti.
 */
final class StatoVistoHttp {
    static final String INTESTAZIONE = "If-Match";
    private static final String DEBOLE = "W/";

    private StatoVistoHttp() {}

    /**
     * Stati in cui il client ammette il comando.
     *
     * @param valore valore dell'intestazione: {@code *} o un elenco di tag separati da virgola, tra virgolette
     * @return stati indicati dai tag forti riconosciuti, vuoto se nessun tag può corrispondere; {@code null} se il
     *         client non pone precondizioni
     */
    static Set<StatoRichiesta> di(String valore) {
        if (valore == null || valore.isBlank()) {
            return null;
        }
        Set<StatoRichiesta> forti = EnumSet.noneOf(StatoRichiesta.class);
        for (String parte : valore.split(",")) {
            String tag = parte.strip();
            if (tag.equals("*")) {
                return null;
            }
            if (!tag.startsWith(DEBOLE)) {
                aggiungiSeStato(forti, tag);
            }
        }
        return Set.copyOf(forti);
    }

    private static void aggiungiSeStato(Set<StatoRichiesta> stati, String tag) {
        String etichetta = tag;
        if (etichetta.length() >= 2 && etichetta.startsWith("\"") && etichetta.endsWith("\"")) {
            etichetta = etichetta.substring(1, etichetta.length() - 1);
        }
        for (StatoRichiesta stato : StatoRichiesta.values()) {
            if (stato.name().equals(etichetta)) {
                stati.add(stato);
                return;
            }
        }
    }
}
