package it.unina.picus.richieste.interno.applicazione;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Porta verso le regole di conservazione dei dati (#42): le richieste che una OPT ha inviato prima della revoca
 * dell'account non si mostrano più negli elenchi del Banco quando i suoi dati hanno superato il periodo di
 * conservazione. La scadenza resta anche se l'account viene riattivato dopo: compaiono solo le richieste nuove.
 */
public interface ConservazioneTitolari {

    /**
     * @param ora istante della consultazione
     * @return per ogni OPT con dati oltre il periodo di conservazione, l'istante fino al quale le richieste che ha
     *         inviato non si mostrano più; vuota se nessuna
     */
    Map<UUID, Instant> datiScadutiFinoA(Instant ora);
}
