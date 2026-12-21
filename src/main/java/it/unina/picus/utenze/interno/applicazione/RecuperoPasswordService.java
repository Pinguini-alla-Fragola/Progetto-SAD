package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.utenze.api.CredenzialiAggiornate;
import it.unina.picus.utenze.interno.dominio.FormatoEmail;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;
import it.unina.picus.utenze.interno.persistenza.TokenRecuperoPasswordJpa;
import it.unina.picus.utenze.interno.persistenza.TokenRecuperoPasswordRepository;

/**
 * Link monouso per il recupero autonomo della password (US #33). Vale solo per gli account attivi: chi è in
 * attesa di attivazione usa il link di attivazione, chi è revocato non riacquista l'accesso. Il link dura
 * 15 minuti e un nuovo link rende inutilizzabile il precedente.
 *
 * <p>Il link precedente non si invalida alla creazione del nuovo, ma solo quando la posta ha accettato
 * l'email: se l'invio fallisce, l'utente conserva l'ultimo link che ha ricevuto davvero. Per questo il percorso
 * ha tre passi, ciascuno in una propria transazione e senza tenere lock durante l'invio:
 * {@link #preparaLink}, l'invio, poi {@link #confermaConsegna} oppure {@link #scartaLink}.</p>
 *
 * <p>Con il link l'utente sceglie la nuova password ({@link #cambiaPassword}), secondo la stessa regola
 * dell'attivazione ({@link PoliticaPassword}).</p>
 *
 * <p>L'ordine dei lock è lo stesso dell'attivazione: prima l'account, poi i suoi token.</p>
 */
@Service
@Transactional
public class RecuperoPasswordService {

    /**
     * Dati per consegnare il link. Il token in chiaro non compare nel testo del record, così non finisce nei log.
     *
     * @param idLink identificativo del link salvato, per confermarlo o scartarlo dopo l'invio
     * @param emailDestinatario indirizzo dell'account
     * @param nomeDestinatario nome mostrato nel saluto
     * @param tokenInChiaro token da inserire nel link
     */
    public record DatiInvioRecupero(UUID idLink, String emailDestinatario, String nomeDestinatario,
            String tokenInChiaro) {
        @Override
        public String toString() {
            return "DatiInvioRecupero[idLink=" + idLink + ", emailDestinatario=" + emailDestinatario + ", token=***]";
        }
    }

    /** Durata fissata dalla US #33 e ripetuta nei testi di email e pagina: non è configurabile. */
    public static final Duration DURATA_VALIDITA = Duration.ofMinutes(15);

    private final AccountRepository accounts;
    private final TokenRecuperoPasswordRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final PasskeyRepository passkey;
    private final ApplicationEventPublisher eventi;
    private final Clock clock;
    private final ConsumoTokenMonouso consumo;
    private final TransactionTemplate transazione;

    @Autowired
    public RecuperoPasswordService(AccountRepository accounts, TokenRecuperoPasswordRepository tokens,
            PasswordEncoder passwordEncoder, PasskeyRepository passkey, ApplicationEventPublisher eventi,
            PlatformTransactionManager transazioni, Clock clock) {
        this.accounts = Objects.requireNonNull(accounts);
        this.tokens = Objects.requireNonNull(tokens);
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder);
        this.passkey = Objects.requireNonNull(passkey);
        this.eventi = Objects.requireNonNull(eventi);
        this.clock = Objects.requireNonNull(clock);
        this.consumo = new ConsumoTokenMonouso(accounts, clock);
        this.transazione = new TransactionTemplate(transazioni);
    }

    /**
     * Crea un nuovo link per l'account attivo che ha questo indirizzo, senza toccare quelli già emessi. Per ogni
     * altro indirizzo (sconosciuto, in attesa di attivazione, revocato) non cambia nulla e il chiamante non deve
     * far capire la differenza.
     *
     * <p>Lo stato si controlla dopo aver preso il lock sull'account, così una revoca arrivata nel frattempo non
     * lascia un link valido.</p>
     *
     * @param email indirizzo digitato dall'utente
     * @return i dati del nuovo link, oppure vuoto se l'indirizzo non è idoneo
     */
    public Optional<DatiInvioRecupero> preparaLink(String email) {
        String chiave = FormatoEmail.chiave(email);
        if (chiave == null) {
            return Optional.empty();
        }
        return accounts.findIdByEmailIgnoreCase(chiave)
                .flatMap(accounts::findByIdForUpdate)
                // Il Banco può aver cambiato l'indirizzo mentre si attendeva il lock: il vecchio non riceve più link.
                .filter(account -> chiave.equalsIgnoreCase(account.getEmail()))
                .filter(AccountJpa::isAttivo)
                .map(this::creaLink);
    }

    /**
     * La posta ha accettato l'email: da ora il link nuovo sostituisce quelli emessi prima. Si invalidano solo i
     * link emessi prima di questo, così due richieste ravvicinate non si annullano a vicenda e resta valido l'ultimo.
     * Se l'account nel frattempo non è più attivo non si fa nulla: la revoca ha già invalidato tutti i link.
     *
     * @param idLink link appena consegnato
     */
    public void confermaConsegna(UUID idLink) {
        tokens.findById(idLink).ifPresent(link -> {
            Optional<AccountJpa> account = accounts.findByIdForUpdate(link.getAccountId());
            if (account.filter(AccountJpa::isAttivo).isPresent()) {
                tokens.invalidaPrecedenti(link.getAccountId(), link.getOrdineEmissione(), Instant.now(clock));
            }
        });
    }

    /**
     * La posta non ha accettato l'email: il link non è mai arrivato a nessuno, quindi si scarta e restano validi
     * quelli di prima, che l'utente può ancora usare.
     *
     * @param idLink link che non è stato consegnato
     */
    public void scartaLink(UUID idLink) {
        // un solo aggiornamento condizionato: non serve il lock e non legge uno stato superato da altre richieste
        tokens.chiudiSeAttivo(idLink, Instant.now(clock));
    }

    /**
     * Sceglie la nuova password con il link di recupero. Cambio della password e consumo del link avvengono nella
     * stessa transazione, sotto il lock dell'account: o succedono entrambi o nessuno dei due. Il link non vale più, e
     * con lui nessun altro link ancora aperto dello stesso account.
     *
     * <p>L'ordine dei lock e i controlli sotto lock sono quelli comuni ai link monouso ({@link ConsumoTokenMonouso}).</p>
     *
     * <p>La password si controlla dopo il link: con un link valido e una password da correggere la transazione
     * non cambia nulla, quindi l'utente può riprovare con lo stesso link. L'hash si calcola prima della transazione,
     * così BCrypt non tiene una connessione né il lock dell'account, e solo se il link si può usare: un link inventato
     * non costa nulla. Il controllo che vale resta quello sotto lock. Va chiamato fuori da una transazione: altrimenti
     * la prima lettura lascerebbe il link in memoria e quella sotto lock non vedrebbe un uso concorrente.</p>
     *
     * @param tokenInChiaro token letto dall'indirizzo del link
     * @param nuovaPassword password scelta dall'utente
     * @throws LinkRecuperoNonValidoException se il link non esiste, è scaduto o già usato, o l'account non è attivo
     * @throws PasswordNonValidaException se la password non rispetta la regola concordata
     */
    @Transactional(propagation = Propagation.SUPPORTS)
    public void cambiaPassword(String tokenInChiaro, String nuovaPassword) {
        // Oltre i 72 byte BCrypt rifiuta la password: la regola lo dirà dopo il controllo del link.
        String hash = PoliticaPassword.confrontabile(nuovaPassword) && isLinkValido(tokenInChiaro)
                ? passwordEncoder.encode(nuovaPassword) : null;
        transazione.executeWithoutResult(stato -> sostituisciPassword(tokenInChiaro, nuovaPassword, hash));
    }

    private void sostituisciPassword(String tokenInChiaro, String nuovaPassword, String hash) {
        var link = consumo.blocca(tokenInChiaro, tokens, AccountJpa::isAttivo,
                rifiuto -> new LinkRecuperoNonValidoException());
        PoliticaPassword.verifica(nuovaPassword, link.account().getEmail(), link.account().getNome());
        if (hash == null) {
            // Un link non torna mai valido fra i due controlli: senza hash non si cambia nulla.
            throw new LinkRecuperoNonValidoException();
        }

        // Link consumato e nuova password nella stessa transazione; poi si chiudono gli altri link aperti
        ConsumoTokenMonouso.consuma(link, tokens);
        UUID accountId = link.account().getId();
        accounts.aggiornaHash(accountId, hash);
        tokens.invalidaTokenAttiviPerAccount(accountId, link.ora());
        // Il recupero si usa soprattutto quando qualcuno ha preso l'account, e può aver registrato una sua
        // passkey: si eliminano tutte, nella stessa transazione. Registrarne una nuova richiede pochi secondi.
        passkey.rimuoviTutteDellAccount(accountId);
        eventi.publishEvent(new CredenzialiAggiornate(accountId));
        eventi.publishEvent(new CambioCredenziali(link.account().getEmail(), AvvisoSicurezza.PASSWORD_REIMPOSTATA));
    }

    /**
     * Dice se il link è ancora utilizzabile: esiste, non è scaduto né usato e l'account è attivo. Non consuma il
     * link: serve alla pagina che deve scegliere tra il modulo di cambio password e l'invito a ripetere la richiesta.
     *
     * @param tokenInChiaro token letto dall'indirizzo del link
     * @return vero se il link è valido in questo momento
     */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public boolean isLinkValido(String tokenInChiaro) {
        return consumo.leggiValido(tokenInChiaro, tokens, AccountJpa::isAttivo).isPresent();
    }

    /**
     * Crea il token per l'account, bloccato dal chiamante. Ogni link ha un numero di emissione strettamente maggiore
     * dei precedenti dell'account, assegnato sotto il lock dell'account: la sostituzione ({@link #confermaConsegna})
     * confronta questo ordine, non il timestamp, che può ripetersi.
     */
    private DatiInvioRecupero creaLink(AccountJpa account) {
        Instant ora = Instant.now(clock);
        long ordineEmissione = tokens.ultimoOrdineEmissione(account.getId()) + 1;
        String tokenInChiaro = TokenMonouso.genera();
        TokenRecuperoPasswordJpa link = tokens.saveAndFlush(new TokenRecuperoPasswordJpa(
                UUID.randomUUID(),
                account.getId(),
                TokenMonouso.impronta(tokenInChiaro),
                ora.plus(DURATA_VALIDITA),
                ora,
                ordineEmissione));
        return new DatiInvioRecupero(link.getId(), account.getEmail(), account.getNome(), tokenInChiaro);
    }
}
