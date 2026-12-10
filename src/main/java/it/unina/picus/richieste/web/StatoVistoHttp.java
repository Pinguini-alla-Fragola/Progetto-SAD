package it.unina.picus.richieste.web;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/**
 * Legge l'intestazione {@code If-Match} dei comandi sulla pratica: il browser vi scrive lo stato che mostrava, ad
 * esempio {@code "IN_PROGRAMMAZIONE"}. Senza intestazione, o con {@code *}, il comando vale sulla pratica com'è.
 * {@code If-Match} usa il confronto forte (RFC 9110, §13.1.1): un tag debole ({@code W/"…"}) non corrisponde mai,
 * quindi una precondizione con soli tag deboli non ammette nessuno stato e il comando viene respinto.
 */
final class StatoVistoHttp {
    static final String INTESTAZIONE = "If-Match";
    private static final String DEBOLE = "W/";

    private StatoVistoHttp() {}

    /**
     * Stati in cui il client ammette il comando.
     *
     * @param valore valore dell'intestazione: {@code *} o un elenco di tag separati da virgola, tra virgolette
     * @return stati indicati dai tag forti, vuoto se ci sono solo tag deboli; {@code null} se il client non pone
     *         precondizioni
     * @throws DatiRichiestaNonValidiException se un tag non è uno stato della richiesta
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
            boolean debole = tag.startsWith(DEBOLE);
            StatoRichiesta stato = stato(debole ? tag.substring(DEBOLE.length()) : tag);
            if (!debole) {
                forti.add(stato);
            }
        }
        return Set.copyOf(forti);
    }

    private static StatoRichiesta stato(String tag) {
        String etichetta = tag;
        if (etichetta.length() >= 2 && etichetta.startsWith("\"") && etichetta.endsWith("\"")) {
            etichetta = etichetta.substring(1, etichetta.length() - 1);
        }
        for (StatoRichiesta stato : StatoRichiesta.values()) {
            if (stato.name().equals(etichetta)) {
                return stato;
            }
        }
        throw new DatiRichiestaNonValidiException(Map.of(INTESTAZIONE, "Indica lo stato della pratica che vedi"));
    }
}
