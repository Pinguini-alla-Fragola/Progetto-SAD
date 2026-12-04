package it.unina.picus.monitoraggio.interno.dominio;

import java.util.Set;
import java.util.UUID;

/**
 * Ricerca negli elenchi delle schede personali, applicata dal database a tutto l'elenco e non solo alla pagina
 * mostrata.
 *
 * @param anno anno delle schede cercate; {@code null} per tutti
 * @param testo testo cercato nell'identificativo e nell'anno della scheda; vuoto per non filtrare
 * @param operatori operatori il cui nome contiene il testo cercato; {@code null} se il nome non conta
 */
public record RicercaSchede(Integer anno, String testo, Set<UUID> operatori) {

    /** Nessun filtro. */
    public static final RicercaSchede TUTTE = new RicercaSchede(null, "", null);

    public RicercaSchede {
        testo = testo == null ? "" : testo.strip();
        operatori = operatori == null ? null : Set.copyOf(operatori);
    }
}
