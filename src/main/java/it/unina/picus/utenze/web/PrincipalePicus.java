package it.unina.picus.utenze.web;

import java.io.Serializable;
import java.security.Principal;
import java.util.List;
import java.util.UUID;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Identità conservata nella sessione HTTP: ID, ruolo e versione delle credenziali all'accesso, nessun dato
 * personale né credenziale. Un cambio di password incrementa la versione e chiude le sessioni precedenti.
 */
record PrincipalePicus(UUID accountId, RuoloUtente ruolo, long versioneCredenziali) implements Principal, Serializable {

    @Override
    public String getName() {
        return accountId.toString();
    }

    /**
     * Autenticazione di Spring Security con questa identità e l'autorità del suo ruolo, all'accesso e a ogni
     * verifica della sessione.
     *
     * @param identita identità verificata
     * @param versioneCredenziali versione delle credenziali registrata all'accesso
     * @param dettagli dettagli della richiesta da conservare
     * @return autenticazione completa
     */
    static UsernamePasswordAuthenticationToken autenticazione(
            IdentitaAutenticata identita, long versioneCredenziali, Object dettagli) {
        var autenticazione = UsernamePasswordAuthenticationToken.authenticated(
                new PrincipalePicus(identita.accountId(), identita.ruolo(), versioneCredenziali), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + identita.ruolo().name())));
        autenticazione.setDetails(dettagli);
        return autenticazione;
    }
}
