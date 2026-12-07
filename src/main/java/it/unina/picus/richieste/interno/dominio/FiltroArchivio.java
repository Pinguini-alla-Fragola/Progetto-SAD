package it.unina.picus.richieste.interno.dominio;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Ricerca nell'archivio degli esiti del Banco (#394), applicata dal database a tutto l'archivio e non solo alla
 * pagina mostrata.
 *
 * @param ricerca esito, parole cercate e verso: dall'esito più recente se {@code piuRecentiPrima}
 * @param dal primo istante compreso dell'esito, {@code null} senza limite
 * @param al primo istante escluso dell'esito, {@code null} senza limite
 * @param datiScaduti per ogni OPT con i dati oltre il periodo di conservazione, l'istante fino al quale le pratiche
 *                    che ha inviato non compaiono; quelle inviate dopo, per esempio dopo una riattivazione, sì
 */
public record FiltroArchivio(FiltroRichieste ricerca, Instant dal, Instant al, Map<UUID, Instant> datiScaduti) {

    public FiltroArchivio {
        Objects.requireNonNull(ricerca, "ricerca");
        datiScaduti = Map.copyOf(datiScaduti);
    }

    /** @return {@code true} se una parola non trova nulla o il periodo è vuoto: l'archivio non va letto */
    public boolean senzaRisultati() {
        return ricerca.senzaRisultati() || dal != null && al != null && !al.isAfter(dal);
    }
}
