package it.unina.picus.richieste.web;

import java.util.Map;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/**
 * Legge l'intestazione {@code If-Match} dei comandi sulla pratica: il browser vi scrive lo stato che mostrava, ad
 * esempio {@code "IN_PROGRAMMAZIONE"}. Senza intestazione, o con {@code *}, il comando vale sulla pratica com'è.
 */
final class StatoVistoHttp {
    static final String INTESTAZIONE = "If-Match";

    private StatoVistoHttp() {}

    /**
     * Stato visto indicato dal client.
     *
     * @param valore valore dell'intestazione, anche tra virgolette o debole ({@code W/"…"})
     * @return stato visto; {@code null} se il client non lo indica
     * @throws DatiRichiestaNonValidiException se il valore non è uno stato della richiesta
     */
    static StatoRichiesta di(String valore) {
        if (valore == null || valore.isBlank() || valore.strip().equals("*")) {
            return null;
        }
        String etichetta = valore.strip();
        if (etichetta.startsWith("W/")) {
            etichetta = etichetta.substring(2);
        }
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
