package it.unina.picus.richieste.interno.dominio;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Ricerca nell'archivio degli esiti del Banco (#394), applicata dal database a tutto l'archivio e non solo alla
 * pagina mostrata.
 *
 * @param ricerca esito, parole cercate e verso: dall'esito più recente se {@code piuRecentiPrima}
 * @param dal primo istante compreso dell'esito, {@code null} senza limite
 * @param al primo istante escluso dell'esito, {@code null} senza limite
 * @param titolariEsclusi OPT i cui dati hanno superato il periodo di conservazione: le loro pratiche non compaiono
 */
public record FiltroArchivio(FiltroRichieste ricerca, Instant dal, Instant al, Set<UUID> titolariEsclusi) {

    public FiltroArchivio {
        Objects.requireNonNull(ricerca, "ricerca");
        titolariEsclusi = Set.copyOf(titolariEsclusi);
    }

    /** @return {@code true} se una parola non trova nulla o il periodo è vuoto: l'archivio non va letto */
    public boolean senzaRisultati() {
        return ricerca.senzaRisultati() || dal != null && al != null && !al.isAfter(dal);
    }
}
