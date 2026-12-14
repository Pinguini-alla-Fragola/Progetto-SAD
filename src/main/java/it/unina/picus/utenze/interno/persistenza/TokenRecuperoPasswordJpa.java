package it.unina.picus.utenze.interno.persistenza;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Link monouso di recupero password: si conserva solo l'impronta del token, valida fino alla scadenza. */
@Entity
@Table(name = "utenze_token_recupero_password")
public class TokenRecuperoPasswordJpa extends TokenMonousoJpa {

    protected TokenRecuperoPasswordJpa() {
    }

    public TokenRecuperoPasswordJpa(UUID id, UUID accountId, String tokenHash, Instant scadenza, Instant creatoIl,
            long ordineEmissione) {
        super(id, accountId, tokenHash, scadenza, creatoIl, ordineEmissione);
    }
}
