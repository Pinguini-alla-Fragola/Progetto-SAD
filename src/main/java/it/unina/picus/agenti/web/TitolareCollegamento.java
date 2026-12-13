package it.unina.picus.agenti.web;

import java.io.Serializable;
import java.security.Principal;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Titolare di un collegamento riletto dal database per un rinnovo: account, ruolo e versione delle credenziali del
 * consenso. Al consenso il titolare è invece la sessione del browser.
 *
 * @param accountId account che ha dato il consenso
 * @param ruolo ruolo al consenso
 * @param versioneCredenziali versione delle credenziali al consenso
 */
record TitolareCollegamento(UUID accountId, RuoloUtente ruolo, long versioneCredenziali)
        implements Principal, Serializable {

    @Override
    public String getName() {
        return accountId.toString();
    }
}
