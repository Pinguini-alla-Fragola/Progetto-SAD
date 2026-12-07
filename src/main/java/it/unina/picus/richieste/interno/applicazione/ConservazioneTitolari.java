package it.unina.picus.richieste.interno.applicazione;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Porta verso le regole di conservazione dei dati (#42): le richieste delle OPT i cui dati hanno superato il
 * periodo di conservazione dopo la revoca dell'account non si mostrano più negli elenchi del Banco.
 */
public interface ConservazioneTitolari {

    /**
     * @param ora istante della consultazione
     * @return account delle OPT con i dati oltre il periodo di conservazione, eventualmente nessuno
     */
    Set<UUID> titolariConDatiScaduti(Instant ora);
}
