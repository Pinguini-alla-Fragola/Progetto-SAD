package it.unina.picus.richieste.interno.applicazione;

import java.util.Map;
import java.util.Objects;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/**
 * Etichette italiane degli stati della richiesta, le stesse in pagine, elenchi e ricerca libera: la ricerca trova una
 * richiesta con le parole che l'utente legge nella riga.
 */
public final class EtichetteStato {
    private static final Map<StatoRichiesta, String> ETICHETTE = Map.of(
            StatoRichiesta.CREATA, "Creata", StatoRichiesta.PRESA_IN_CARICO, "Presa in carico",
            StatoRichiesta.IN_PROGRAMMAZIONE, "In programmazione", StatoRichiesta.CONFERMATA, "Confermata",
            StatoRichiesta.RIFIUTATA, "Rifiutata", StatoRichiesta.ANNULLATA, "Annullata");

    private EtichetteStato() {}

    /**
     * Etichetta di uno stato.
     *
     * @param stato stato della richiesta
     * @return etichetta mostrata all'utente
     */
    public static String di(StatoRichiesta stato) {
        return ETICHETTE.get(Objects.requireNonNull(stato, "stato"));
    }

    /** {@return tutte le etichette, per stato; non modificabile} */
    public static Map<StatoRichiesta, String> tutte() {
        return ETICHETTE;
    }
}
