package it.unina.picus.richieste.interno.dominio;

import java.util.Set;
import java.util.UUID;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/**
 * Ricerca negli elenchi delle richieste, applicata dal database a tutto l'elenco e non solo alla pagina mostrata.
 *
 * @param stato stato delle richieste cercate; {@code null} per tutti gli stati dell'elenco
 * @param corrispondenze riferimenti trovati dal testo cercato; {@code null} se non si cerca un testo
 * @param piuRecentiPrima ordine di invio dalla più recente invece che dalla meno recente
 */
public record FiltroRichieste(StatoRichiesta stato, Corrispondenze corrispondenze, boolean piuRecentiPrima) {

    /** Nessun filtro, in ordine di arrivo. */
    public static final FiltroRichieste TUTTE = new FiltroRichieste(null, null, false);

    /** @return {@code true} se il testo cercato non corrisponde a nessuna misura, OPT o comune */
    public boolean senzaRisultati() {
        return corrispondenze != null && corrispondenze.nessuna();
    }

    /**
     * Misure, OPT e comuni il cui nome contiene il testo cercato. Una richiesta corrisponde se ne cita almeno uno;
     * i nomi vivono nel Catalogo e in Utenze, qui arrivano solo gli identificativi.
     *
     * @param misure identificativi delle misure
     * @param titolari account delle OPT titolari
     * @param comuni codici dei comuni
     */
    public record Corrispondenze(Set<Long> misure, Set<UUID> titolari, Set<String> comuni) {

        public Corrispondenze {
            misure = Set.copyOf(misure);
            titolari = Set.copyOf(titolari);
            comuni = Set.copyOf(comuni);
        }

        boolean nessuna() {
            return misure.isEmpty() && titolari.isEmpty() && comuni.isEmpty();
        }
    }
}
