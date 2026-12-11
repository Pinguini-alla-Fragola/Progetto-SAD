package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.AccountAggiornato;
import it.unina.picus.utenze.api.CredenzialiAggiornate;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.PasskeyException.Motivo;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.PasskeyJpa;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;
import it.unina.picus.utenze.interno.persistenza.UserHandlePasskeyJpa;
import it.unina.picus.utenze.interno.persistenza.UserHandlePasskeyRepository;

/**
 * Registrazione, rinomina e rimozione delle passkey da un account autenticato. Si salva solo la parte pubblica
 * della credenziale. Registrare e rimuovere richiedono la password dell'account, verificata a ogni richiesta e fuori
 * dalla transazione di scrittura: BCrypt dura centinaia di millisecondi e non deve tenere connessione o lock.
 */
@Service
class ServizioGestionePasskey implements GestionePasskey {

    private static final Logger LOG = LoggerFactory.getLogger(ServizioGestionePasskey.class);

    private final CerimonieWebAuthn cerimonie;
    private final RegolePasskey regole;
    private final AccountRepository accounts;
    private final PasskeyRepository passkey;
    private final UserHandlePasskeyRepository handles;
    private final PasswordEncoder encoder;
    private final ApplicationEventPublisher eventi;
    private final Clock clock;
    private final TransactionTemplate transazione;
    private final int massimoPerAccount;

    ServizioGestionePasskey(CerimonieWebAuthn cerimonie, RegolePasskey regole, AccountRepository accounts,
            PasskeyRepository passkey, UserHandlePasskeyRepository handles, PasswordEncoder encoder,
            ApplicationEventPublisher eventi, Clock clock, PlatformTransactionManager transazioni,
            @Value("${picus.utenze.passkey.massimo-per-account}") int massimoPerAccount) {
        this.cerimonie = cerimonie;
        this.regole = regole;
        this.accounts = accounts;
        this.passkey = passkey;
        this.handles = handles;
        this.encoder = encoder;
        this.eventi = eventi;
        this.clock = clock;
        this.transazione = new TransactionTemplate(transazioni);
        this.massimoPerAccount = massimoPerAccount;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PasskeyRegistrata> elenca(IdentitaAutenticata identita) {
        AccountJpa account = regole.accountAttivo(identita);
        return passkey.findByAccountIdOrderByCreataIlAsc(account.getId()).stream().map(RegolePasskey::vista).toList();
    }

    @Override
    @Transactional(propagation = Propagation.SUPPORTS)
    public SfidaPasskey avviaRegistrazione(IdentitaAutenticata identita, String password, String etichetta) {
        // Il nome si controlla prima della password: un nome dimenticato non consuma un tentativo.
        String nome = RegolePasskey.etichetta(etichetta);
        AccountJpa account = regole.accountAttivo(identita);
        confermaIdentita(account, password);
        UUID accountId = account.getId();
        // La versione è quella delle credenziali con cui la password è stata appena confermata.
        return transazione.execute(stato -> {
            rifiutaOltreIlLimite(accountId);
            return cerimonie.sfidaRegistrazione(accountId, account.getEmail(), account.getNome(),
                    regole.userHandle(accountId), nome, account.getVersioneCredenziali());
        });
    }

    @Override
    @Transactional
    public PasskeyRegistrata concludiRegistrazione(IdentitaAutenticata identita, SfidaPasskey sfida,
            String risposta) {
        UUID accountId = identita == null ? null : identita.accountId();
        if (accountId == null || !cerimonie.valida(sfida, accountId)) {
            throw new PasskeyException(Motivo.SFIDA_NON_VALIDA);
        }
        // Prima l'account, poi le sue passkey: serializza registrazioni, rimozioni e revoche dello stesso account.
        AccountJpa account = accounts.findByIdForUpdate(accountId).filter(AccountJpa::isAttivo).orElse(null);
        ControlloAccesso.richiedi(account != null, "Gestione delle passkey riservata a un account attivo");
        richiediCredenzialiInvariate(sfida, account);
        rifiutaOltreIlLimite(accountId);
        CredenzialeRegistrata credenziale = cerimonie.verificaRegistrazione(sfida, risposta);
        richiediUserHandleDellAccount(accountId, credenziale);
        PasskeyRegistrata registrata = salva(new PasskeyJpa(accountId, credenziale.credentialId(),
                credenziale.chiavePubblica(), credenziale.contatore(), sfida.etichetta(), Instant.now(clock),
                credenziale.backupIdoneo(), credenziale.backupAttivo()));
        eventi.publishEvent(new CambioCredenziali(account.getEmail(), AvvisoSicurezza.PASSKEY_AGGIUNTA));
        eventi.publishEvent(new AccountAggiornato(accountId));
        return registrata;
    }

    @Override
    @Transactional
    public PasskeyRegistrata rinomina(IdentitaAutenticata identita, UUID passkeyId, String etichetta) {
        String nome = RegolePasskey.etichetta(etichetta);
        AccountJpa account = regole.accountAttivo(identita);
        PasskeyJpa registrata = passkeyId == null ? null
                : passkey.findByIdAndAccountId(passkeyId, account.getId()).orElse(null);
        if (registrata == null) {
            throw new PasskeyException(Motivo.NON_TROVATA);
        }
        registrata.rinomina(nome);
        eventi.publishEvent(new AccountAggiornato(identita.accountId()));
        return RegolePasskey.vista(registrata);
    }

    @Override
    @Transactional(propagation = Propagation.SUPPORTS)
    public long rimuovi(IdentitaAutenticata identita, UUID passkeyId, String password, long versioneSessione) {
        AccountJpa account = regole.accountAttivo(identita);
        confermaIdentita(account, password);
        return transazione.execute(stato -> rimuoviConfermata(account, passkeyId, versioneSessione));
    }

    private long rimuoviConfermata(AccountJpa account, UUID passkeyId, long versioneSessione) {
        UUID accountId = account.getId();
        // Prima l'account, poi le sue passkey, come revoca e recupero della password: con l'ordine opposto una
        // rimozione e una revoca concorrenti si bloccherebbero a vicenda. L'aggiornamento della versione blocca la
        // riga dell'account dopo BCrypt e riesce solo se le credenziali sono ancora quelle della sessione: se nel
        // frattempo sono cambiate (password, recupero, un'altra rimozione), la sessione non va riallineata.
        if (accounts.incrementaVersioneCredenzialiSeInvariata(accountId, versioneSessione) != 1) {
            throw new PasskeyException(Motivo.SESSIONE_NON_VALIDA);
        }
        // L'eccezione annulla anche l'aumento della versione. Una revoca confermata nel frattempo ha già eliminato
        // le passkey: qui non si rimuove nulla e la risposta è 404.
        if (passkeyId == null || passkey.rimuoviDellAccount(passkeyId, accountId) == 0) {
            throw new PasskeyException(Motivo.NON_TROVATA);
        }
        // Le sessioni aperte con la versione di prima si chiudono, comprese quelle aperte con la passkey tolta.
        eventi.publishEvent(new CredenzialiAggiornate(accountId));
        eventi.publishEvent(new CambioCredenziali(account.getEmail(), AvvisoSicurezza.PASSKEY_RIMOSSA));
        return versioneSessione + 1;
    }

    /** La password dell'account va ripetuta a ogni registrazione o rimozione: la sessione da sola non basta. */
    private void confermaIdentita(AccountJpa account, String password) {
        String hash = account.getPasswordHash();
        if (!PoliticaPassword.confrontabile(password) || hash == null || !encoder.matches(password, hash)) {
            throw new PasskeyException(Motivo.CONFERMA_IDENTITA);
        }
    }

    private void rifiutaOltreIlLimite(UUID accountId) {
        if (passkey.countByAccountId(accountId) >= massimoPerAccount) {
            throw new PasskeyException(Motivo.LIMITE_RAGGIUNTO);
        }
    }

    /**
     * La password confermata all'avvio vale per le credenziali di allora: dopo un recupero o un cambio di password
     * la sfida, già consumata, non autorizza più la registrazione.
     */
    private static void richiediCredenzialiInvariate(SfidaPasskey sfida, AccountJpa account) {
        if (!Objects.equals(sfida.versioneCredenziali(), account.getVersioneCredenziali())) {
            LOG.info("Registrazione della passkey non riuscita (causa=credenziali-cambiate)");
            throw new PasskeyException(Motivo.SFIDA_NON_VALIDA);
        }
    }

    /** Lo user handle delle opzioni deve essere quello dell'account: lo conserva il dispositivo con la passkey. */
    private void richiediUserHandleDellAccount(UUID accountId, CredenzialeRegistrata credenziale) {
        String handleAccount = handles.findById(accountId).map(UserHandlePasskeyJpa::getUserHandle).orElse(null);
        if (handleAccount == null || !handleAccount.equals(credenziale.userHandle())) {
            LOG.info("Registrazione della passkey non riuscita (causa=user-handle)");
            throw new PasskeyException(Motivo.REGISTRAZIONE_NON_RIUSCITA);
        }
    }

    private PasskeyRegistrata salva(PasskeyJpa nuova) {
        try {
            return RegolePasskey.vista(passkey.saveAndFlush(nuova));
        } catch (DataIntegrityViolationException e) {
            // Credenziale già registrata: la libreria esclude quelle note, resta solo una corsa tra due richieste.
            throw new PasskeyException(Motivo.REGISTRAZIONE_NON_RIUSCITA);
        }
    }
}
