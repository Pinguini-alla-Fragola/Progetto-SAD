package it.unina.picus.utenze.interno.persistenza;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;
import jakarta.persistence.Column;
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
    private Instant revocatoIl;
    @Column(name = "dati_scaduti_fino_a")
    private Instant datiScadutiFinoA;
    @Convert(converter = TemaInterfacciaJpa.class)
    private TemaInterfaccia tema = TemaInterfaccia.PREDEFINITO;
    @Convert(converter = AspettoInterfacciaJpa.class)
    private AspettoInterfaccia aspetto = AspettoInterfaccia.PREDEFINITO;
    /** Lo scrive il database all'inserimento, così vale per ogni strada che crea un account. */
    @Column(insertable = false, updatable = false)
    private Instant creatoIl;
    private UUID creatoDa;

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

    /**
     * Revoca l'accesso e registra quando, perché da quel momento si contano gli anni di conservazione dei dati.
     *
     * @param istante momento della revoca
     */
    public void revoca(Instant istante) {
        if (isRevocato()) {
            throw new IllegalStateException("L'account è già stato revocato");
        }
        this.stato = StatoUtenza.REVOCATO;
        this.revocatoIl = Objects.requireNonNull(istante, "istante obbligatorio");
    }

    /**
     * Riporta un account revocato allo stato che aveva prima della revoca: attivo se aveva già scelto una password,
     * altrimenti in attesa di attivazione. La versione delle credenziali cambia, così una sessione aperta prima della
     * revoca non torna valida.
     *
     * @return stato dell'account dopo la riattivazione
     */
    public StatoUtenza riattiva() {
        if (!isRevocato()) {
            throw new IllegalStateException("Solo un account revocato può essere riattivato");
        }
        this.stato = passwordHash == null ? StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE : StatoUtenza.ATTIVO;
        this.revocatoIl = null;
        this.versioneCredenziali++;
        return stato;
    }

    /**
     * Segna come scaduti per sempre i dati legati all'account fino all'istante indicato, compreso. Serve quando un
     * account torna dopo la fine della conservazione: i dati di prima non devono riapparire, quelli nuovi sì. Nessuna
     * operazione successiva sposta indietro il limite.
     *
     * @param istante ultimo istante dei dati scaduti
     */
    public void segnaDatiScadutiFinoA(Instant istante) {
        Objects.requireNonNull(istante, "istante obbligatorio");
        if (datiScadutiFinoA == null || istante.isAfter(datiScadutiFinoA)) {
            datiScadutiFinoA = istante;
        }
    }

    /**
     * Sostituisce l'indirizzo di accesso, che si salva in minuscolo come alla creazione.
     *
     * @param nuovaEmail indirizzo già validato e libero
     */
    public void cambiaEmail(String nuovaEmail) {
        if (isRevocato()) {
            throw new IllegalStateException("L'indirizzo di un account revocato non si cambia");
        }
        this.email = chiaveEmail(Objects.requireNonNull(nuovaEmail, "email obbligatoria"));
    }
    public void attivaConPassword(String nuovoPasswordHash) {
        if (!isInAttesaDiAttivazione()) {
            throw new IllegalStateException("Solo un account in attesa di attivazione può essere attivato");
        }
        this.passwordHash = Objects.requireNonNull(nuovoPasswordHash, "passwordHash obbligatorio");
        this.stato = StatoUtenza.ATTIVO;
    }

    /**
     * Ricorda quale account del Banco ha creato questo, per mostrarlo nel dettaglio.
     *
     * @param autore account che ha chiesto la creazione
     */
    public void registraAutore(UUID autore) {
        this.creatoDa = Objects.requireNonNull(autore, "autore obbligatorio");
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
    public Instant getRevocatoIl() { return revocatoIl; }
    public Instant getDatiScadutiFinoA() { return datiScadutiFinoA; }
    public Instant getCreatoIl() { return creatoIl; }
    public UUID getCreatoDa() { return creatoDa; }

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
