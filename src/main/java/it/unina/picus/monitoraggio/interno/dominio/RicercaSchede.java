package it.unina.picus.monitoraggio.interno.dominio;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Ricerca negli elenchi delle schede personali, applicata dal database a tutto l'elenco e non solo alla pagina
 * mostrata. Una scheda corrisponde al testo cercato se ogni sua parola compare fra i campi mostrati nella riga.
 *
 * @param anno anno delle schede cercate; {@code null} per tutti
 * @param parole parole cercate; nessuna per non filtrare
 */
public record RicercaSchede(Integer anno, List<ParolaScheda> parole) {

    /** Nessun filtro. */
    public static final RicercaSchede TUTTE = new RicercaSchede(null, List.of());

    public RicercaSchede {
        parole = List.copyOf(parole);
    }

    /**
     * Una parola cercata nell'identificativo e nel periodo della scheda e, se l'elenco li mostra, nel titolare.
     *
     * @param parola parola cercata
     * @param operatori operatori il cui nome contiene la parola; {@code null} se l'elenco non mostra il titolare
     */
    public record ParolaScheda(String parola, Set<UUID> operatori) {

        public ParolaScheda {
            operatori = operatori == null ? null : Set.copyOf(operatori);
        }
    }
}
