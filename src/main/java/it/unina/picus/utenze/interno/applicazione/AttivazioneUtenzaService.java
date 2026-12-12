package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.utenze.api.AccountAggiornato;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.dominio.ArchivioConsensi;
import it.unina.picus.utenze.interno.dominio.FormatoEmail;
import it.unina.picus.utenze.interno.dominio.TipoConsenso;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.TokenAttivazioneJpa;
import it.unina.picus.utenze.interno.persistenza.TokenAttivazioneRepository;

/**
 * Servizio comune per la generazione dei token monouso di attivazione utenza e
 * l'impostazione iniziale della password (Task #147). Vale per OPT e Operatori: il link dura 72 ore
 * (regole degli accessi) e un nuovo link rende inutilizzabile il precedente. OPT e operatori attivano l'account solo
 * accettando i Termini e possono escludersi dalla misurazione delle aperture delle email (#262), che resta attiva se
 * non la escludono: le due scelte si registrano con l'attivazione, ciascuna con la versione del testo che la pagina ha
 * mostrato. Una scelta fatta su un testo poi cambiato non si registra, tranne l'esclusione.
 */
@Service
@Transactional
public class AttivazioneUtenzaService {

    private final AccountRepository accounts;
    private final AccountBloccati bloccati;
    private final TokenAttivazioneRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final Duration durataValidita;
    private final Clock clock;
    private final ConsumoTokenMonouso consumo;
    private final TransactionTemplate transazione;
    private final ApplicationEventPublisher eventi;
    private final ArchivioConsensi consensi;

    @SuppressWarnings("java:S107") // dipendenze necessarie: account, link, password, consensi, transazioni, tempo
    AttivazioneUtenzaService(
            AccountRepository accounts,
            AccountBloccati bloccati,
            TokenAttivazioneRepository tokens,
            PasswordEncoder passwordEncoder,
            PlatformTransactionManager transazioni,
            ApplicationEventPublisher eventi,
            ArchivioConsensi consensi,
            @Value("${picus.utenze.attivazione.validita}") Duration durataValidita,
            Clock clock) {
        this.accounts = Objects.requireNonNull(accounts);
        this.bloccati = Objects.requireNonNull(bloccati);
        this.tokens = Objects.requireNonNull(tokens);
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder);
        this.durataValidita = Objects.requireNonNull(durataValidita);
        this.clock = Objects.requireNonNull(clock);
        this.consumo = new ConsumoTokenMonouso(accounts, clock);
        this.transazione = new TransactionTemplate(transazioni);
        this.eventi = Objects.requireNonNull(eventi);
        this.consensi = Objects.requireNonNull(consensi);
    }

    /**
     * Scelte fatte nella pagina di attivazione (#262), con le versioni dei testi che la pagina ha mostrato. Per il
     * Banco non valgono: il suo account non riceve email misurate e non ha caselle da spuntare.
     *
     * @param accettaTermini {@code true} se l'account accetta i Termini e condizioni, obbligatori per OPT e operatori
     * @param consensoMisurazione {@code true} se resta nella misurazione delle aperture delle email, casella già
     *                            spuntata nella pagina; {@code false} se se ne esclude
     * @param versioneTermini versione dei Termini mostrata, {@code null} se la pagina non l'ha indicata
     * @param versioneInformativa versione dell'informativa mostrata, {@code null} se la pagina non l'ha indicata
     */
    public record SceltaAttivazione(boolean accettaTermini, boolean consensoMisurazione, String versioneTermini,
            String versioneInformativa) {}

    /**
     * Account che un link valido attiva.
     *
     * @param email email dell'account, mostrata in sola lettura
     * @param consensiRichiesti {@code true} per OPT e operatori, che leggono i testi e scelgono prima di confermare
     * @param versioneTermini versione dei Termini da mostrare, {@code null} per il Banco
     * @param versioneInformativa versione dell'informativa da mostrare, {@code null} per il Banco
     */
    public record AccountDaAttivare(String email, boolean consensiRichiesti, String versioneTermini,
            String versioneInformativa) {

        /** Account con le versioni dei testi in vigore, solo se deve scegliere. */
        AccountDaAttivare(String email, boolean consensiRichiesti) {
            this(email, consensiRichiesti, consensiRichiesti ? TipoConsenso.TERMINI.testo().versione() : null,
                    consensiRichiesti ? TipoConsenso.MISURAZIONE_APERTURE.testo().versione() : null);
        }
    }

    /** OPT e operatori ricevono le email misurate e accettano i Termini; il Banco no. */
    static boolean consensiRichiesti(RuoloUtente ruolo) {
        return ruolo == RuoloUtente.OPT || ruolo == RuoloUtente.OPERATORE;
    }

    /** Dati per consegnare il link. Il token in chiaro non compare mai nel testo del record, così non finisce nei log. */
    public record DatiInvioAttivazione(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
        @Override
        public String toString() {
            return "DatiInvioAttivazione[emailDestinatario=" + emailDestinatario + ", token=***]";
        }
    }

    /**
     * Link appena creato, non ancora consegnato, per chi lo chiede con la propria email.
     *
     * @param accountId account a cui appartiene il link, per concludere il reinvio dopo l'invio
     * @param dati dati per la consegna
     */
    public record LinkPreparato(UUID accountId, DatiInvioAttivazione dati) {}

    /**
     * Genera un nuovo token monouso per un account in attesa di attivazione,
     * invalida eventuali token precedenti ancora attivi sotto lock e restituisce
     * i dati per la consegna post-commit. L'account deve essere appena inserito
     * nella transazione corrente oppure già bloccato dal chiamante.
     */
    public DatiInvioAttivazione preparaTokenAttivazione(AccountJpa account) {
        Objects.requireNonNull(account, "account obbligatorio");
        if (!account.isInAttesaDiAttivazione()) {
            throw new IllegalStateException("L'account non è in stato IN_ATTESA_DI_ATTIVAZIONE");
        }

        // L'account è già bloccato: l'aggiornamento chiude i link precedenti senza caricarli uno per uno.
        Instant ora = Instant.now(clock);
        UUID accountId = account.getId();
        tokens.invalidaTokenAttiviPerAccount(accountId, ora);
        // Nuovo account o nuovo invito: il Banco vede l'uno e la data dell'altro nell'elenco degli account.
        eventi.publishEvent(new AccountAggiornato(accountId));
        return creaToken(account, ora, false);
    }

    /**
     * Emette un token monouso per un account del ruolo atteso ancora in attesa di attivazione: vale sia per il
     * primo link, alla creazione, sia per i reinvii, che sostituiscono il link precedente.
     *
     * <p>Mantiene lo stesso ordine dei lock di {@link #attivaAccount} e {@code ServizioAmministrazioneUtenze.revocaAccount}
     * (prima l'account, poi i token pendenti) e rilegge i token attivi dopo l'acquisizione del lock
     * sull'account per serializzare eventuali reinvii concorrenti ed evitare doppi token attivi.</p>
     */
    public DatiInvioAttivazione rigeneraTokenPerAccount(UUID accountId, RuoloUtente ruoloAtteso) {
        AccountJpa account = bloccaAccountPerReinvio(accountId, ruoloAtteso);
        return preparaTokenAttivazione(account);
    }

    /** Prima l'account, poi i suoi token: ruolo e stato si controllano sotto il lock dell'account. */
    private AccountJpa bloccaAccountPerReinvio(UUID accountId, RuoloUtente ruoloAtteso) {
        Objects.requireNonNull(ruoloAtteso, "ruoloAtteso obbligatorio");
        return bloccati.perOperazione(accountId, ruoloAtteso,
                "Il reinvio dell'invito è consentito solo per account con ruolo " + ruoloAtteso.name() + ".",
                AccountJpa::isInAttesaDiAttivazione, "L'account non è in attesa di attivazione.");
    }

    /**
     * Primo passo del reinvio richiesto da chi possiede l'indirizzo, senza sessione: crea un nuovo link solo se
     * l'email appartiene a un account in attesa di attivazione, di qualsiasi ruolo, e non tocca quelli già
     * emessi. Per ogni altro indirizzo (sconosciuto, già attivo, revocato) non succede nulla e il chiamante non
     * deve far capire la differenza.
     *
     * <p>Il link precedente si invalida solo quando la posta ha accettato l'email: l'esito si registra con
     * {@link #concludeReinvio}, e se l'invio fallisce l'utente conserva l'ultimo link che ha ricevuto davvero. I
     * tre passi sono transazioni separate, così durante l'invio non c'è nessun lock.</p>
     *
     * <p>Lo stato si controlla dopo aver preso il lock sull'account, così una attivazione o una revoca arrivata
     * nel frattempo non lascia un link valido.</p>
     *
     * @param email indirizzo digitato dall'utente
     * @return il link creato, oppure vuoto se l'indirizzo non è idoneo
     */
    public Optional<LinkPreparato> preparaTokenPerEmail(String email) {
        String chiave = FormatoEmail.chiave(email);
        if (chiave == null) {
            return Optional.empty();
        }
        return accounts.findIdByEmailIgnoreCase(chiave)
                .flatMap(accounts::findByIdForUpdate)
                // Il Banco può aver cambiato l'indirizzo mentre si attendeva il lock: il vecchio non riceve più link.
                .filter(account -> chiave.equalsIgnoreCase(account.getEmail()))
                .filter(AccountJpa::isInAttesaDiAttivazione)
                .map(a -> new LinkPreparato(a.getId(), creaToken(a, Instant.now(clock), false)));
    }

    /**
     * Primo passo del reinvio del Banco: crea un nuovo link per l'account del ruolo atteso ancora in attesa di
     * attivazione, senza chiudere quelli già emessi. Il link nuovo sostituisce i precedenti solo quando
     * {@link #concludeReinvio} registra che la posta lo ha accettato; se l'invio fallisce, l'utente conserva l'ultimo
     * link che ha ricevuto davvero.
     *
     * @param accountId account in attesa di attivazione
     * @param ruoloAtteso ruolo che l'account deve avere
     * @return dati per consegnare il nuovo link
     */
    public DatiInvioAttivazione preparaReinvio(UUID accountId, RuoloUtente ruoloAtteso) {
        AccountJpa account = bloccaAccountPerReinvio(accountId, ruoloAtteso);
        return creaToken(account, Instant.now(clock), false);
    }

    /**
     * Verifica che un token esista, non sia scaduto e non sia già stato usato.
     */
    @Transactional(readOnly = true)
    public boolean isTokenValido(String tokenInChiaro) {
        return emailDaAttivare(tokenInChiaro).isPresent();
    }

    /**
     * Email dell'account che il link attiva, se il link si può ancora usare: la pagina la mostra in sola lettura sopra
     * la scelta della password. Chi ha il link ha ricevuto l'email a quell'indirizzo.
     *
     * @param tokenInChiaro token del link, può essere nullo
     * @return l'email, vuota se il link è scaduto, già usato, inventato o l'account non è più da attivare
     */
    @Transactional(readOnly = true)
    public Optional<String> emailDaAttivare(String tokenInChiaro) {
        return daAttivare(tokenInChiaro).map(AccountDaAttivare::email);
    }

    /**
     * Account che il link attiva, se il link si può ancora usare: la pagina mostra l'email e, a OPT e operatori, i
     * testi da leggere con le due caselle e le loro versioni, che tornano con le scelte.
     *
     * @param tokenInChiaro token del link, può essere nullo
     * @return l'account, vuoto se il link è scaduto, già usato, inventato o l'account non è più da attivare
     */
    @Transactional(readOnly = true)
    public Optional<AccountDaAttivare> daAttivare(String tokenInChiaro) {
        return consumo.leggiValido(tokenInChiaro, tokens, AccountJpa::isInAttesaDiAttivazione)
                .map(account -> new AccountDaAttivare(account.getEmail(), consensiRichiesti(account.getRuolo())));
    }

    /**
     * Consuma il token monouso in modo atomico (ordine lock: prima account, poi token, vedi
     * {@link ConsumoTokenMonouso}), imposta l'hash BCrypt della nuova password e attiva l'account.
     *
     * <p>L'hash si calcola prima di aprire la transazione: BCrypt dura centinaia di millisecondi e non deve tenere
     * una connessione né il lock dell'account.</p>
     *
     * <p>OPT e operatori attivano solo accettando i Termini: senza, il link resta valido e l'account in attesa. Le due
     * scelte si registrano nella transazione dell'attivazione. Accettazione e misurazione valgono solo sul testo
     * mostrato: se i Termini o l'informativa non sono più quelli in vigore, il link resta valido e la pagina chiede di
     * rileggerli. L'esclusione dalla misurazione vale su qualunque versione.</p>
     *
     * @throws TerminiNonAccettatiException se un'OPT o un operatore non accetta i Termini
     * @throws TestiCambiatiException se una scelta è stata fatta su un testo che non è più in vigore
     */
    @Transactional(propagation = Propagation.SUPPORTS)
    public void attivaAccount(String tokenInChiaro, String nuovaPassword, SceltaAttivazione scelte) {
        Objects.requireNonNull(scelte, "scelte obbligatorie");
        PoliticaPassword.verifica(nuovaPassword);
        String hash = passwordEncoder.encode(nuovaPassword);
        transazione.executeWithoutResult(stato -> {
            var link = consumo.blocca(tokenInChiaro, tokens, AccountJpa::isInAttesaDiAttivazione,
                    AttivazioneUtenzaService::linkNonValido);
            AccountJpa account = link.account();
            boolean conConsensi = consensiRichiesti(account.getRuolo());
            if (conConsensi && !scelte.accettaTermini()) {
                throw new TerminiNonAccettatiException();
            }
            if (conConsensi && !sulTestoInVigore(scelte)) {
                throw new TestiCambiatiException();
            }
            // Le parole del contesto sono dell'account: si controllano quando il link dice quale è.
            PoliticaPassword.verifica(nuovaPassword, account.getEmail(), account.getNome());
            ConsumoTokenMonouso.consuma(link, tokens);
            account.attivaConPassword(hash);
            accounts.saveAndFlush(account);
            if (conConsensi) {
                registraScelte(account.getId(), scelte);
            }
            eventi.publishEvent(new AccountAggiornato(account.getId()));
        });
    }

    /** Termini e informativa della misurazione sono quelli in vigore; l'esclusione vale su ogni versione. */
    private static boolean sulTestoInVigore(SceltaAttivazione scelte) {
        return TipoConsenso.TERMINI.testo().versione().equals(scelte.versioneTermini())
                && (!scelte.consensoMisurazione()
                        || TipoConsenso.MISURAZIONE_APERTURE.testo().versione().equals(scelte.versioneInformativa()));
    }

    /** Ogni scelta con la versione mostrata, uguale a quella in vigore; l'esclusione con quella in vigore. */
    private void registraScelte(UUID accountId, SceltaAttivazione scelte) {
        Instant ora = Instant.now(clock);
        consensi.registra(accountId, TipoConsenso.TERMINI, true, scelte.versioneTermini(), ora);
        consensi.registra(accountId, TipoConsenso.MISURAZIONE_APERTURE, scelte.consensoMisurazione(),
                scelte.consensoMisurazione() ? scelte.versioneInformativa()
                        : TipoConsenso.MISURAZIONE_APERTURE.testo().versione(), ora);
    }

    private static TokenAttivazioneNonValidoException linkNonValido(ConsumoTokenMonouso.Rifiuto rifiuto) {
        return new TokenAttivazioneNonValidoException(switch (rifiuto) {
            case MANCANTE -> "Link di attivazione non valido o mancante.";
            case SCONOSCIUTO -> "Link di attivazione non valido.";
            case SENZA_ACCOUNT -> "Account associato non trovato.";
            case ACCOUNT_NON_IDONEO -> "L'account non è più attivabile.";
            case SCADUTO_O_USATO -> "Il link di attivazione è scaduto o è già stato utilizzato.";
        });
    }

    /**
     * Crea il link di un tentativo di consegna con l'account già bloccato dalla coda.
     * I tentativi precedenti possono aver già raggiunto la casella del destinatario.
     */
    DatiInvioAttivazione preparaTokenImportazioneOpt(AccountJpa account) {
        return creaToken(account, Instant.now(clock), true);
    }

    /**
     * Ultimo passo del reinvio: se la posta ha accettato l'email il link nuovo sostituisce i precedenti, altrimenti
     * viene scartato e restano validi quelli di prima. Va chiamato dopo aver tolto, se c'è, l'invito dalla coda
     * dell'importazione CSV ({@link ConclusioneReinvio}), per tenere l'ordine dei lock coda, account, token.
     *
     * @param accountId account che ha ricevuto il link
     * @param dati link preparato per questo reinvio
     * @param riuscito consegna accettata dal server SMTP oppure completata in modalità simulata
     */
    void concludeReinvio(UUID accountId, DatiInvioAttivazione dati, boolean riuscito) {
        var account = accounts.findByIdForUpdate(accountId);
        if (account.isEmpty() || !account.get().isInAttesaDiAttivazione()) {
            return;
        }

        String hash = TokenMonouso.impronta(dati.tokenInChiaro());
        var attivi = tokens.findAttiviByAccountIdForUpdate(accountId);
        var tokenInviato = attivi.stream().filter(token -> token.getTokenHash().equals(hash)).findFirst();
        if (tokenInviato.isEmpty()) {
            return;
        }

        var inviato = tokenInviato.get();
        Instant ora = Instant.now(clock);
        if (!riuscito) {
            inviato.segnaComeUsato(ora);
            return;
        }

        // Anche i link CSV preparati durante l'invio manuale sono sostituiti.
        attivi.stream()
                .filter(token -> token.isDaImportazioneOpt() || token.getOrdineEmissione() < inviato.getOrdineEmissione())
                .forEach(token -> token.segnaComeUsato(ora));
        eventi.publishEvent(new AccountAggiornato(accountId));
    }

    /**
     * Salva un nuovo token senza toccare quelli già emessi. Ogni token ha un numero di emissione strettamente
     * maggiore dei precedenti dell'account, ed è questo ordine, e non il timestamp, che dice quale link sostituisce
     * quale.
     */
    private DatiInvioAttivazione creaToken(AccountJpa account, Instant ora, boolean daImportazioneOpt) {
        // L'inserimento dell'account o il suo lock serializza le emissioni anche su più istanze.
        long ordineEmissione = tokens.ultimoOrdineEmissione(account.getId()) + 1;
        String tokenInChiaro = TokenMonouso.genera();
        tokens.saveAndFlush(new TokenAttivazioneJpa(
                UUID.randomUUID(), account.getId(), TokenMonouso.impronta(tokenInChiaro),
                ora.plus(durataValidita), ora, daImportazioneOpt, ordineEmissione));
        return new DatiInvioAttivazione(account.getEmail(), account.getNome(), tokenInChiaro);
    }
}
