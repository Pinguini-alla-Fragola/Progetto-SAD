package it.unina.picus.utenze.web;

import java.util.List;
import java.util.function.Predicate;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.IndirizziRegistrati;

/**
 * Collega il form di login di Spring Security alla verifica del modulo Utenze, applicando il limite
 * sui tentativi. Funziona con qualunque implementazione di {@link AutenticazioneUtenze} (reale o stub).
 *
 * <p>Prima di ogni tentativo dice al limitatore se l'email appartiene a un account, così il contatore di un
 * account non si perde sotto un'ondata di indirizzi inventati (#25). La consultazione avviene per ogni email,
 * esistente o no, e la risposta non cambia: messaggi e tempi restano gli stessi. Nel profilo skeleton, senza
 * database, tutte le email sono trattate come sconosciute.</p>
 */
@Component
class AutenticazionePicus implements AuthenticationProvider {

    private final AutenticazioneUtenze utenze;
    private final LimitatoreAccessi limitatore;
    private final Predicate<String> registrata;

    @Autowired
    AutenticazionePicus(AutenticazioneUtenze utenze, LimitatoreAccessi limitatore,
            ObjectProvider<IndirizziRegistrati> indirizzi) {
        this(utenze, limitatore, consultazione(indirizzi.getIfAvailable()));
    }

    AutenticazionePicus(AutenticazioneUtenze utenze, LimitatoreAccessi limitatore, Predicate<String> registrata) {
        this.utenze = utenze;
        this.limitatore = limitatore;
        this.registrata = registrata;
    }

    private static Predicate<String> consultazione(IndirizziRegistrati indirizzi) {
        return indirizzi == null ? email -> false : indirizzi::registrato;
    }

    @Override
    public Authentication authenticate(Authentication richiesta) throws AuthenticationException {
        String email = richiesta.getName();
        Object credenziale = richiesta.getCredentials();
        String password = credenziale == null ? null : credenziale.toString();

        String chiave = LimitatoreAccessi.chiave(email);
        if (!limitatore.ammetti(chiave, registrata.test(email))) {
            throw new LockedException("Troppi tentativi"); // gestita come messaggio generico di attesa
        }

        var accesso = utenze.verificaAccesso(email, password)
                .orElseThrow(() -> new BadCredentialsException("Credenziali non valide"));
        limitatore.azzera(chiave);

        IdentitaAutenticata identita = accesso.identita();
        var autenticata = UsernamePasswordAuthenticationToken.authenticated(
                new PrincipalePicus(identita.accountId(), identita.ruolo(), accesso.versioneCredenziali()), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + identita.ruolo().name())));
        autenticata.setDetails(richiesta.getDetails());
        return autenticata;
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
