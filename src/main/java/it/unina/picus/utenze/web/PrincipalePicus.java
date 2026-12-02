package it.unina.picus.utenze.web;

import java.io.Serializable;
import java.security.Principal;
import java.util.UUID;

import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

/**
 * Identità conservata nella sessione HTTP: ID, ruolo e versione delle credenziali all'accesso, nessun dato
 * personale né credenziale. Un cambio di password incrementa la versione e chiude le sessioni precedenti.
 */
record PrincipalePicus(UUID accountId, RuoloUtente ruolo, long versioneCredenziali) implements Principal, Serializable {

    @Override
    public String getName() {
        return accountId.toString();
    }
}
