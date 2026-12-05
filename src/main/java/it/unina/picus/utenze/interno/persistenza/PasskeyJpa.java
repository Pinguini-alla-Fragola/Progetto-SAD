package it.unina.picus.utenze.interno.persistenza;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Passkey WebAuthn di un account. Conserva solo la parte pubblica della credenziale: identificativo, chiave
 * pubblica, contatore delle firme e dati di servizio. Identificativo, chiave e user handle sono in base64url.
 */
@Entity
@Table(name = "utenze_passkey")
public class PasskeyJpa {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID accountId;
    private String credentialId;
    private String chiavePubblica;
    private String userHandle;
    private long contatoreFirme;
    private String etichetta;
    private Instant creataIl;
    private Instant ultimoUsoIl;

    protected PasskeyJpa() {
    }

    public PasskeyJpa(UUID accountId, String credentialId, String chiavePubblica, String userHandle,
            long contatoreFirme, String etichetta, Instant creataIl) {
        this.accountId = Objects.requireNonNull(accountId, "accountId obbligatorio");
        this.credentialId = Objects.requireNonNull(credentialId, "credentialId obbligatorio");
        this.chiavePubblica = Objects.requireNonNull(chiavePubblica, "chiavePubblica obbligatoria");
        this.userHandle = Objects.requireNonNull(userHandle, "userHandle obbligatorio");
        this.contatoreFirme = contatoreFirme;
        this.etichetta = Objects.requireNonNull(etichetta, "etichetta obbligatoria");
        this.creataIl = Objects.requireNonNull(creataIl, "creataIl obbligatorio");
    }

    /**
     * Registra un accesso riuscito con questa passkey.
     *
     * @param nuovoContatore contatore delle firme restituito dal dispositivo
     * @param ora istante dell'accesso
     */
    public void registraUso(long nuovoContatore, Instant ora) {
        this.contatoreFirme = nuovoContatore;
        this.ultimoUsoIl = Objects.requireNonNull(ora, "ora obbligatoria");
    }

    public UUID getId() { return id; }
    public UUID getAccountId() { return accountId; }
    public String getCredentialId() { return credentialId; }
    public String getChiavePubblica() { return chiavePubblica; }
    public String getUserHandle() { return userHandle; }
    public long getContatoreFirme() { return contatoreFirme; }
    public String getEtichetta() { return etichetta; }
    public Instant getCreataIl() { return creataIl; }
    public Instant getUltimoUsoIl() { return ultimoUsoIl; }
}
