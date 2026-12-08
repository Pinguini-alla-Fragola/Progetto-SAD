package it.unina.picus.monitoraggio.interno.dominio;

import java.util.LinkedHashMap;
import java.util.Map;

/** Raccoglie gli errori di una scheda per campo, il primo per ciascun campo, e li segnala tutti insieme. */
final class ErroriCampi {

    private final Map<String, String> campi = new LinkedHashMap<>();

    void aggiungi(String campo, String messaggio) {
        campi.putIfAbsent(campo, messaggio);
    }

    /** @throws DatiSchedaNonValidiException se c'è almeno un errore */
    void lancia() {
        if (!campi.isEmpty()) {
            throw new DatiSchedaNonValidiException(campi);
        }
    }
}
