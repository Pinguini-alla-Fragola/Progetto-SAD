package it.unina.picus.utenze.web;

import java.util.function.Predicate;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.IndirizziRegistrati;

/**
 * Collega il form di login di Spring Security alla verifica del modulo Utenze, applicando il limite
 * sui tentativi.
 *
 * <p>Prima di ogni tentativo dice al limitatore se l'email appartiene a un account, così il contatore di un
 * account non si perde sotto un'ondata di indirizzi inventati (#25). La consultazione avviene per ogni email,
 * esistente o no, e la risposta non cambia: messaggi e tempi restano gli stessi.</p>
 */
@Component
class AutenticazionePicus implements AuthenticationProvider {

    private final AutenticazioneUtenze utenze;
    private final LimitatoreAccessi limitatore;
    private final Predicate<String> registrata;

    @Autowired
    AutenticazionePicus(AutenticazioneUtenze utenze, LimitatoreAccessi limitatore,
            IndirizziRegistrati indirizzi) {
        this(utenze, limitatore, indirizzi::registrato);
    }

    AutenticazionePicus(AutenticazioneUtenze utenze, LimitatoreAccessi limitatore, Predicate<String> registrata) {
        this.utenze = utenze;
        this.limitatore = limitatore;
        this.registrata = registrata;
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
        return PrincipalePicus.autenticazione(identita, accesso.versioneCredenziali(), richiesta.getDetails());
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
