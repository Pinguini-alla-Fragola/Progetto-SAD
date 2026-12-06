package it.unina.picus.registro.web;

import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Account e ruolo di un'autenticazione di Spring Security, letti come li scrive il modulo Utenze: il nome è
 * l'identificativo dell'account, l'autorità è {@code ROLE_} seguito dal ruolo. Un valore diverso resta non noto.
 *
 * @param accountId identificativo dell'account; {@code null} se non noto
 * @param ruolo ruolo dell'account; {@code null} se non noto
 */
record AttoreRichiesta(UUID accountId, RuoloUtente ruolo) {

    private static final Map<String, RuoloUtente> AUTORITA = Arrays.stream(RuoloUtente.values())
            .collect(Collectors.toUnmodifiableMap(ruolo -> "ROLE_" + ruolo.name(), ruolo -> ruolo));

    /**
     * Attore di un'autenticazione completa.
     *
     * @param autenticazione autenticazione corrente; anche {@code null}
     * @return attore; vuoto senza autenticazione o per un utente anonimo
     */
    static Optional<AttoreRichiesta> da(Authentication autenticazione) {
        if (autenticazione == null || !autenticazione.isAuthenticated()
                || autenticazione instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        return Optional.of(new AttoreRichiesta(account(autenticazione.getName()),
                ruolo(autenticazione.getAuthorities())));
    }

    private static UUID account(String nome) {
        try {
            return nome == null ? null : UUID.fromString(nome);
        } catch (IllegalArgumentException nonIdentificativo) {
            return null;
        }
    }

    private static RuoloUtente ruolo(Collection<? extends GrantedAuthority> autorita) {
        return autorita.stream().map(GrantedAuthority::getAuthority).filter(Objects::nonNull)
                .map(AUTORITA::get).filter(Objects::nonNull)
                .findFirst().orElse(null);
    }
}
