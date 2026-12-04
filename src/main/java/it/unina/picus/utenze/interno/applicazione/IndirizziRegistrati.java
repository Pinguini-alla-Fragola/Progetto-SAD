package it.unina.picus.utenze.interno.applicazione;

import java.util.Objects;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.interno.dominio.FormatoEmail;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;

/**
 * Dice se un indirizzo appartiene a un account, in qualsiasi stato. Serve al limite dei tentativi di accesso, che
 * tiene contatori esatti per gli account e non li dimentica mai dentro la finestra (#25). Il risultato non arriva
 * mai a chi tenta l'accesso.
 */
@Component
@Profile("!skeleton")
public class IndirizziRegistrati {

    private final AccountRepository accounts;

    IndirizziRegistrati(AccountRepository accounts) {
        this.accounts = Objects.requireNonNull(accounts);
    }

    /**
     * @param email indirizzo così come è stato digitato
     * @return se esiste un account con questo indirizzo, senza distinguere maiuscole e spazi ai lati
     */
    @Transactional(readOnly = true)
    public boolean registrato(String email) {
        String chiave = FormatoEmail.chiave(email);
        return chiave != null && accounts.existsByEmailIgnoreCase(chiave);
    }
}
