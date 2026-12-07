package it.unina.picus.utenze.interno.applicazione;

import java.util.Optional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.dominio.ReferenteOpt;

/** Referente dell'OPT autenticata, che l'OPT consulta e aggiorna dal proprio profilo (#402). */
public interface ReferentiOpt {

    /**
     * Legge il referente dell'OPT della sessione.
     *
     * @param opt identità ricavata dal server, mai un identificativo scelto dal client
     * @return il referente, oppure vuoto se l'OPT non l'ha ancora indicato
     * @throws it.unina.picus.shared.AccessoNegatoException se l'identità non è un'OPT attiva
     */
    Optional<ReferenteOpt> consulta(IdentitaAutenticata opt);

    /**
     * Sostituisce il referente dell'OPT della sessione. Account, email di accesso e richieste restano gli stessi.
     *
     * @param opt identità ricavata dal server, mai un identificativo scelto dal client
     * @param nome nome inserito
     * @param cognome cognome inserito
     * @return il referente salvato, ripulito
     * @throws it.unina.picus.utenze.interno.dominio.ReferenteNonValidoException se nome o cognome non sono validi
     * @throws it.unina.picus.shared.AccessoNegatoException se l'identità non è un'OPT attiva
     */
    ReferenteOpt aggiorna(IdentitaAutenticata opt, String nome, String cognome);
}
