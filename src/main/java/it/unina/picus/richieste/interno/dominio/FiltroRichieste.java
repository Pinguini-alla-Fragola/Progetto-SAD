package it.unina.picus.richieste.interno.dominio;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/**
 * Ricerca negli elenchi delle richieste, applicata dal database a tutto l'elenco e non solo alla pagina mostrata.
 *
 * <p>Una richiesta corrisponde al testo cercato se ogni sua parola compare nella misura, nella OPT, nel comune o
 * nell'etichetta dello stato della richiesta.
 *
 * @param stato stato delle richieste cercate; {@code null} per tutti gli stati dell'elenco
 * @param parole riferimenti trovati da ciascuna parola cercata; nessuna voce se non si cerca un testo
 * @param piuRecentiPrima ordine di invio dalla più recente invece che dalla meno recente
 */
public record FiltroRichieste(StatoRichiesta stato, List<Corrispondenze> parole, boolean piuRecentiPrima) {

    /** Nessun filtro, in ordine di arrivo. */
    public static final FiltroRichieste TUTTE = new FiltroRichieste(null, List.of(), false);

    public FiltroRichieste {
        parole = List.copyOf(parole);
    }

    /** @return {@code true} se almeno una parola cercata non corrisponde a nessuna misura, OPT, comune o stato */
    public boolean senzaRisultati() {
        return parole.stream().anyMatch(Corrispondenze::nessuna);
    }

    /**
     * Misure, OPT, comuni e stati il cui nome o etichetta contiene una parola cercata. Una richiesta trova la parola se
     * ne cita almeno uno; i nomi vivono nel Catalogo e in Utenze, qui arrivano solo gli identificativi.
     *
     * @param misure identificativi delle misure
     * @param titolari account delle OPT titolari
     * @param comuni codici dei comuni
     * @param stati stati la cui etichetta, quella mostrata negli elenchi, contiene la parola
     */
    public record Corrispondenze(Set<Long> misure, Set<UUID> titolari, Set<String> comuni,
            Set<StatoRichiesta> stati) {

        public Corrispondenze {
            misure = Set.copyOf(misure);
            titolari = Set.copyOf(titolari);
            comuni = Set.copyOf(comuni);
            stati = Set.copyOf(stati);
        }

        /** @return {@code true} se la parola non compare in nessuna misura, OPT, comune o stato */
        public boolean nessuna() {
            return misure.isEmpty() && titolari.isEmpty() && comuni.isEmpty() && stati.isEmpty();
        }
    }
}
