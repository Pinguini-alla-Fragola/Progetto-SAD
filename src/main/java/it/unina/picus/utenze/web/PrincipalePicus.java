package it.unina.picus.utenze.web;

import java.io.Serializable;
import java.security.Principal;
import java.util.UUID;

import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

/** Identità e revisione delle credenziali conservate nella sessione HTTP. */
record PrincipalePicus(UUID accountId, RuoloUtente ruolo, long versioneCredenziali) implements Principal, Serializable {

    @Override
    public String getName() {
        return accountId.toString();
    }
}
