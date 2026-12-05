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
 * pubblica, contatore delle firme e dati di servizio. Identificativo e chiave sono in base64url. Lo user handle
 * è uno per account e sta in {@link UserHandlePasskeyJpa}. Il contatore si aggiorna solo con
 * {@link PasskeyRepository#registraUso}.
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
    private long contatoreFirme;
    private String etichetta;
    private Instant creataIl;
    private Instant ultimoUsoIl;

    protected PasskeyJpa() {
    }

    public PasskeyJpa(UUID accountId, String credentialId, String chiavePubblica, long contatoreFirme,
            String etichetta, Instant creataIl) {
        this.accountId = Objects.requireNonNull(accountId, "accountId obbligatorio");
        this.credentialId = Objects.requireNonNull(credentialId, "credentialId obbligatorio");
        this.chiavePubblica = Objects.requireNonNull(chiavePubblica, "chiavePubblica obbligatoria");
        this.contatoreFirme = contatoreFirme;
        this.etichetta = Objects.requireNonNull(etichetta, "etichetta obbligatoria");
        this.creataIl = Objects.requireNonNull(creataIl, "creataIl obbligatorio");
    }

    public UUID getId() { return id; }
    public UUID getAccountId() { return accountId; }
    public String getCredentialId() { return credentialId; }
    public String getChiavePubblica() { return chiavePubblica; }
    public long getContatoreFirme() { return contatoreFirme; }
    public String getEtichetta() { return etichetta; }
    public Instant getCreataIl() { return creataIl; }
    public Instant getUltimoUsoIl() { return ultimoUsoIl; }
}