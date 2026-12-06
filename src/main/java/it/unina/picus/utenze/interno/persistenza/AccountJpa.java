package it.unina.picus.utenze.interno.persistenza;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
    @Enumerated(EnumType.STRING)
    private RuoloUtente ruolo;
    @Enumerated(EnumType.STRING)
    private StatoUtenza stato;
    private long versioneCredenziali;
    @Convert(converter = TemaInterfacciaJpa.class)
    private TemaInterfaccia tema = TemaInterfaccia.PREDEFINITO;

    protected AccountJpa() {
    }

    AccountJpa(String email, String passwordHash, String nome, RuoloUtente ruolo, StatoUtenza stato) {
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
        account.ruolo = Objects.requireNonNull(ruolo, "ruolo obbligatorio");
        account.stato = StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE;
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
        if (isRevocato()) {
            throw new IllegalStateException("L'account è già stato revocato");
        }
        this.stato = StatoUtenza.REVOCATO;
    }
    public void attivaConPassword(String nuovoPasswordHash) {
        if (!isInAttesaDiAttivazione()) {
            throw new IllegalStateException("Solo un account in attesa di attivazione può essere attivato");
        }
        this.passwordHash = Objects.requireNonNull(nuovoPasswordHash, "passwordHash obbligatorio");
        this.stato = StatoUtenza.ATTIVO;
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
    public RuoloUtente getRuolo() { return ruolo; }
    public StatoUtenza getStato() { return stato; }
    public long getVersioneCredenziali() { return versioneCredenziali; }

    /** @return vero se l'account può accedere */
    public boolean isAttivo() {
        return stato == StatoUtenza.ATTIVO;
    }

    /** @return vero se l'account aspetta ancora di scegliere la password */
    public boolean isInAttesaDiAttivazione() {
        return stato == StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE;
    }

    /** @return vero se l'account è stato revocato e non può più accedere */
    public boolean isRevocato() {
        return stato == StatoUtenza.REVOCATO;
    }

    /**
     * @param atteso ruolo da confrontare
     * @return vero se l'account ha il ruolo indicato
     */
    public boolean haRuolo(RuoloUtente atteso) {
        return ruolo == atteso;
    }
}
