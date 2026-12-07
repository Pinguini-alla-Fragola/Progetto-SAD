package it.unina.picus.utenze.interno.persistenza;

import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Identificativo opaco dell'utente per WebAuthn (user handle): uno per account, assegnato alla prima
 * registrazione e mai cambiato. È casuale, in base64url, e non contiene dati personali.
 */
@Entity
@Table(name = "utenze_passkey_utente")
public class UserHandlePasskeyJpa {
    @Id
    private UUID accountId;
    private String userHandle;

    protected UserHandlePasskeyJpa() {
    }

    public UserHandlePasskeyJpa(UUID accountId, String userHandle) {
        this.accountId = Objects.requireNonNull(accountId, "accountId obbligatorio");
        this.userHandle = Objects.requireNonNull(userHandle, "userHandle obbligatorio");
    }

    public UUID getAccountId() { return accountId; }
    public String getUserHandle() { return userHandle; }
}
