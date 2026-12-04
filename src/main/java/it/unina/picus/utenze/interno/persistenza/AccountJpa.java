package it.unina.picus.utenze.interno.persistenza;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "utenze_account")
public class AccountJpa {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private String email;
    private String passwordHash;
    private String nome;
    private String ruolo;
    private String stato;
    private long versioneCredenziali;

    protected AccountJpa() {
    }

    public AccountJpa(String email, String passwordHash, String nome, String ruolo, String stato) {
        this.email = chiaveEmail(email);
        this.passwordHash = passwordHash;
        this.nome = nome;
        this.ruolo = ruolo;
        this.stato = stato;
    }

    public static AccountJpa inAttesaDiAttivazione(String email, String nome, RuoloUtente ruolo) {
        AccountJpa account = new AccountJpa();
        account.email = chiaveEmail(Objects.requireNonNull(email, "email obbligatoria"));
        account.nome = Objects.requireNonNull(nome, "nome obbligatorio");
        account.ruolo = Objects.requireNonNull(ruolo, "ruolo obbligatorio").name();
        account.stato = StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE.name();
        account.passwordHash = null;
        return account;
    }

    /**
     * L'email si salva in minuscolo: identifica l'account senza distinguere le maiuscole, come l'indice unico
     * {@code utenze_account_email_key} su {@code lower(email)}.
     */
    private static String chiaveEmail(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    public void revoca() {
        if (StatoUtenza.REVOCATO.name().equals(this.stato)) {
            throw new IllegalStateException("L'account è già stato revocato");
        }
        if (!StatoUtenza.ATTIVO.name().equals(this.stato)
                && !StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE.name().equals(this.stato)) {
            throw new IllegalStateException("Stato utenza non revocabile: " + this.stato);
        }
        this.stato = StatoUtenza.REVOCATO.name();
    }
    public void attivaConPassword(String nuovoPasswordHash) {
        if (!StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE.name().equals(this.stato)) {
            throw new IllegalStateException("Solo un account in attesa di attivazione può essere attivato");
        }
        this.passwordHash = Objects.requireNonNull(nuovoPasswordHash, "passwordHash obbligatorio");
        this.stato = StatoUtenza.ATTIVO.name();
    }

    /**
     * Cambia il nome visualizzato dell'account.
     *
     * @param nuovoNome nome già validato
     */
    public void rinomina(String nuovoNome) {
        this.nome = Objects.requireNonNull(nuovoNome, "nome obbligatorio");
    }

    public UUID getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getNome() { return nome; }
    public String getRuolo() { return ruolo; }
    public String getStato() { return stato; }
    public long getVersioneCredenziali() { return versioneCredenziali; }

    /** @return vero se l'account può accedere */
    public boolean isAttivo() {
        return StatoUtenza.ATTIVO.name().equals(stato);
    }
}
