package it.unina.picus.registro.web;

import java.util.UUID;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Autenticazioni dei test di unità della #376, nella forma che scrive il modulo Utenze: il nome è l'identificativo
 * dell'account e l'unica autorità è {@code ROLE_} seguito dal ruolo.
 */
final class AutenticazioniDiProva {

    private AutenticazioniDiProva() {
    }

    /**
     * @param account account autenticato
     * @param ruolo ruolo dell'account
     * @return autenticazione completa
     */
    static Authentication utente(UUID account, RuoloUtente ruolo) {
        return UsernamePasswordAuthenticationToken.authenticated(account.toString(), null,
            AuthorityUtils.createAuthorityList("ROLE_" + ruolo.name()));
    }

    /** @return utente anonimo, come lo crea Spring Security per una richiesta senza sessione */
    static Authentication anonimo() {
        return new AnonymousAuthenticationToken("chiave", "anonymousUser",
            AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));
    }
}
