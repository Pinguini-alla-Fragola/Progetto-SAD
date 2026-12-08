package it.unina.picus.utenze.interno.applicazione;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.shared.Testo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.yubico.webauthn.AssertionRequest;
import com.yubico.webauthn.AssertionResult;
import com.yubico.webauthn.FinishAssertionOptions;
import com.yubico.webauthn.FinishRegistrationOptions;
import com.yubico.webauthn.RegistrationResult;
import com.yubico.webauthn.RelyingParty;
import com.yubico.webauthn.StartAssertionOptions;
import com.yubico.webauthn.StartRegistrationOptions;
import com.yubico.webauthn.data.AuthenticatorSelectionCriteria;
import com.yubico.webauthn.data.ByteArray;
import com.yubico.webauthn.data.PublicKeyCredential;
import com.yubico.webauthn.data.PublicKeyCredentialCreationOptions;
import com.yubico.webauthn.data.ResidentKeyRequirement;
import com.yubico.webauthn.data.UserIdentity;
import com.yubico.webauthn.data.UserVerificationRequirement;
import com.yubico.webauthn.exception.AssertionFailedException;
import com.yubico.webauthn.exception.RegistrationFailedException;

import it.unina.picus.shared.Testo.Impaginazione;
import it.unina.picus.utenze.api.CredenzialiAggiornate;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze.AccessoVerificato;
import it.unina.picus.utenze.interno.applicazione.PasskeyException.Motivo;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.CredenzialiWebAuthn;
import it.unina.picus.utenze.interno.persistenza.PasskeyJpa;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;
import it.unina.picus.utenze.interno.persistenza.UserHandlePasskeyJpa;
import it.unina.picus.utenze.interno.persistenza.UserHandlePasskeyRepository;

/**
 * Registrazione, accesso e rimozione delle passkey. Verifica con la libreria WebAuthn e salva solo la parte
 * pubblica della credenziale. Chiavi private, dati biometrici e payload del browser non arrivano mai qui né nei
 * log: i log riportano solo il tipo dell'errore.
 *
 * <p>Registrare e rimuovere richiedono la password dell'account, verificata a ogni richiesta. Un accesso fallito
 * ha sempre lo stesso esito, qualunque ne sia la causa, compreso un account revocato. La conferma d'identità di un
 * account già autenticato accetta solo una sua passkey.</p>
 */
@Service
class ServizioPasskey implements GestionePasskey, AccessoPasskey, ConfermaPasskey {

    static final int LUNGHEZZA_MAX_RISPOSTA = 16 * 1024;
    /** Nome di una registrazione avviata prima che il nome fosse obbligatorio, con la sfida ancora in sessione. */
    static final String ETICHETTA_PREDEFINITA = "Passkey";
    private static final int LUNGHEZZA_USER_HANDLE = 32;
    private static final String ESITO_ACCESSO = "Accesso con passkey non riuscito";
    private static final String ESITO_CONFERMA = "Conferma con passkey non riuscita";
    private static final Logger LOG = LoggerFactory.getLogger(ServizioPasskey.class);
    private static final SecureRandom CASUALE = new SecureRandom();

    private final RelyingParty rp;
    private final AccountRepository accounts;
    private final PasskeyRepository passkey;
    private final UserHandlePasskeyRepository handles;
    private final PasswordEncoder encoder;
    private final ApplicationEventPublisher eventi;
    private final Clock clock;
    private final Duration durataSfida;
    private final int massimoPerAccount;

    ServizioPasskey(RelyingParty rp, AccountRepository accounts, PasskeyRepository passkey,
            UserHandlePasskeyRepository handles, PasswordEncoder encoder, ApplicationEventPublisher eventi, Clock clock,
            @Value("${picus.utenze.passkey.durata-sfida:PT5M}") Duration durataSfida,
            @Value("${picus.utenze.passkey.massimo-per-account:10}") int massimoPerAccount) {
        this.rp = rp;
        this.accounts = accounts;
        this.passkey = passkey;
        this.handles = handles;
        this.encoder = encoder;
        this.eventi = eventi;
        this.clock = clock;
        this.durataSfida = durataSfida;
        this.massimoPerAccount = massimoPerAccount;
    }

    // ---------- gestione, da account autenticato ----------

    @Override
    @Transactional(readOnly = true)
    public List<PasskeyRegistrata> elenca(IdentitaAutenticata identita) {
        AccountJpa account = accountAttivo(identita);
        return passkey.findByAccountIdOrderByCreataIlAsc(account.getId()).stream()
                .map(ServizioPasskey::vista).toList();
    }

    @Override
    @Transactional
    public SfidaPasskey avviaRegistrazione(IdentitaAutenticata identita, String password, String etichetta) {
        // Il nome si controlla prima della password: un nome dimenticato non consuma un tentativo.
        String nome = etichetta(etichetta);
        AccountJpa account = accountAttivo(identita);
        confermaIdentita(account, password);
        long versioneCredenziali = account.getVersioneCredenziali();
        UUID accountId = account.getId();
        if (passkey.countByAccountId(accountId) >= massimoPerAccount) {
            throw new PasskeyException(Motivo.LIMITE_RAGGIUNTO);
        }
        String email = account.getEmail();
        String nomeAccount = account.getNome();
        ByteArray userHandle = userHandle(accountId);

        PublicKeyCredentialCreationOptions opzioni = rp.startRegistration(StartRegistrationOptions.builder()
                .user(UserIdentity.builder()
                        .name(email)
                        .displayName(nomeAccount)
                        .id(userHandle)
                        .build())
                .authenticatorSelection(AuthenticatorSelectionCriteria.builder()
                        .residentKey(ResidentKeyRequirement.REQUIRED)
                        .userVerification(UserVerificationRequirement.REQUIRED)
                        .build())
                .timeout(durataSfida.toMillis())
                .build());
        try {
            return new SfidaPasskey(opzioni.toCredentialsCreateJson(), opzioni.toJson(), accountId, nome,
                    scadenza(), versioneCredenziali);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Opzioni di registrazione WebAuthn non serializzabili", e);
        }
    }

    @Override
    @Transactional
    public PasskeyRegistrata concludiRegistrazione(IdentitaAutenticata identita, SfidaPasskey sfida,
            String risposta) {
        UUID accountId = identita == null ? null : identita.accountId();
        if (accountId == null || !sfidaValida(sfida, accountId)) {
            throw new PasskeyException(Motivo.SFIDA_NON_VALIDA);
        }
        // Prima l'account, poi le sue passkey: serializza registrazioni, rimozioni e revoche dello stesso account.
        AccountJpa account = accounts.findByIdForUpdate(accountId).filter(AccountJpa::isAttivo).orElse(null);
        ControlloAccesso.richiedi(account != null, "Gestione delle passkey riservata a un account attivo");
        // La password confermata all'avvio vale per le credenziali di allora: dopo un recupero o un cambio di
        // password la sfida, già consumata, non autorizza più la registrazione.
        if (!Objects.equals(sfida.versioneCredenziali(), account.getVersioneCredenziali())) {
            LOG.info("Registrazione della passkey non riuscita (causa=credenziali-cambiate)");
            throw new PasskeyException(Motivo.SFIDA_NON_VALIDA);
        }
        if (passkey.countByAccountId(accountId) >= massimoPerAccount) {
            throw new PasskeyException(Motivo.LIMITE_RAGGIUNTO);
        }
        if (risposta == null || risposta.length() > LUNGHEZZA_MAX_RISPOSTA) {
            throw new PasskeyException(Motivo.REGISTRAZIONE_NON_RIUSCITA);
        }

        PublicKeyCredentialCreationOptions richiesta;
        RegistrationResult esito;
        long contatore;
        try {
            richiesta = PublicKeyCredentialCreationOptions.fromJson(sfida.stato());
            var credenziale = PublicKeyCredential.parseRegistrationResponseJson(risposta);
            // finishRegistration (step 16) legge i dati della credenziale senza controllarli: li verifichiamo prima.
            if (credenziale.getResponse().getAttestation().getAuthenticatorData()
                    .getAttestedCredentialData().isEmpty()) {
                LOG.info("Registrazione della passkey non riuscita (causa=senza-credenziale)");
                throw new PasskeyException(Motivo.REGISTRAZIONE_NON_RIUSCITA);
            }
            if (!ContestoBrowserPasskey.primoLivello(credenziale.getResponse().getClientDataJSON())) {
                LOG.info("Registrazione della passkey non riuscita (causa=contesto-non-di-primo-livello)");
                throw new PasskeyException(Motivo.REGISTRAZIONE_NON_RIUSCITA);
            }
            esito = rp.finishRegistration(FinishRegistrationOptions.builder()
                    .request(richiesta).response(credenziale).build());
            contatore = credenziale.getResponse().getAttestation().getAuthenticatorData().getSignatureCounter();
        } catch (IOException | RegistrationFailedException e) {
            LOG.info("Registrazione della passkey non riuscita (causa={})", e.getClass().getSimpleName());
            throw new PasskeyException(Motivo.REGISTRAZIONE_NON_RIUSCITA);
        }
        // Lo user handle delle opzioni deve essere quello dell'account: lo conserva il dispositivo con la passkey.
        String handleAccount = handles.findById(accountId).map(UserHandlePasskeyJpa::getUserHandle).orElse(null);
        if (handleAccount == null || !handleAccount.equals(richiesta.getUser().getId().getBase64Url())) {
            LOG.info("Registrazione della passkey non riuscita (causa=user-handle)");
            throw new PasskeyException(Motivo.REGISTRAZIONE_NON_RIUSCITA);
        }

        PasskeyJpa nuova = new PasskeyJpa(accountId, esito.getKeyId().getId().getBase64Url(),
                esito.getPublicKeyCose().getBase64Url(), contatore,
                sfida.etichetta() == null ? ETICHETTA_PREDEFINITA : sfida.etichetta(), Instant.now(clock),
                esito.isBackupEligible(), esito.isBackedUp());
        try {
            return vista(passkey.saveAndFlush(nuova));
        } catch (DataIntegrityViolationException e) {
            // Credenziale già registrata: la libreria esclude quelle note, resta solo una corsa tra due richieste.
            throw new PasskeyException(Motivo.REGISTRAZIONE_NON_RIUSCITA);
        }
    }

    @Override
    @Transactional
    public PasskeyRegistrata rinomina(IdentitaAutenticata identita, UUID passkeyId, String etichetta) {
        String nome = etichetta(etichetta);
        AccountJpa account = accountAttivo(identita);
        PasskeyJpa registrata = passkeyId == null ? null
                : passkey.findByIdAndAccountId(passkeyId, account.getId()).orElse(null);
        if (registrata == null) {
            throw new PasskeyException(Motivo.NON_TROVATA);
        }
        registrata.rinomina(nome);
        return vista(registrata);
    }

    @Override
    @Transactional
    public long rimuovi(IdentitaAutenticata identita, UUID passkeyId, String password, long versioneSessione) {
        AccountJpa account = accountAttivo(identita);
        confermaIdentita(account, password);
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
        return versioneSessione + 1;
    }

    // ---------- accesso, senza sessione ----------

    @Override
    public SfidaPasskey avviaAccesso() {
        AssertionRequest richiesta = rp.startAssertion(StartAssertionOptions.builder()
                .userVerification(UserVerificationRequirement.REQUIRED)
                .timeout(durataSfida.toMillis())
                .build());
        try {
            return new SfidaPasskey(richiesta.toCredentialsGetJson(), richiesta.toJson(), null, null, scadenza());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Opzioni di accesso WebAuthn non serializzabili", e);
        }
    }

    @Override
    @Transactional
    public AccessoVerificato concludiAccesso(SfidaPasskey sfida, String risposta) {
        if (!sfidaValida(sfida, null)) {
            throw nonRiuscito();
        }
        AssertionResult esito = verificaRisposta(sfida, risposta, ESITO_ACCESSO);
        String credentialId = esito.getCredential().getCredentialId().getBase64Url();
        PasskeyJpa usata = passkey.findByCredentialId(credentialId).orElseThrow(ServizioPasskey::nonRiuscito);
        // Solo dopo la verifica: un account non attivo, revocato compreso, ha lo stesso esito di una passkey non valida.
        AccountJpa account = accounts.findById(usata.getAccountId()).filter(AccountJpa::isAttivo)
                .orElseThrow(ServizioPasskey::nonRiuscito);
        registraUso(esito, credentialId, ESITO_ACCESSO);
        return new AccessoVerificato(new IdentitaAutenticata(account.getId(), account.getRuolo()),
                account.getVersioneCredenziali());
    }

    // ---------- conferma d'identità, da account autenticato ----------

    @Override
    @Transactional(readOnly = true)
    public boolean disponibile(UUID accountId) {
        return accountId != null && passkey.countByAccountId(accountId) > 0;
    }

    @Override
    @Transactional(readOnly = true)
    public SfidaPasskey avviaConferma(IdentitaAutenticata identita) {
        AccountJpa account = accountAttivo(identita);
        UUID accountId = account.getId();
        ByteArray userHandle = handles.findById(accountId)
                .map(h -> CredenzialiWebAuthn.byteArray(h.getUserHandle())).orElse(null);
        if (userHandle == null || passkey.countByAccountId(accountId) == 0) {
            throw new PasskeyException(Motivo.NON_TROVATA);
        }
        // Con lo user handle dell'account la libreria elenca solo le sue passkey e, alla conclusione, rifiuta le altre.
        AssertionRequest richiesta = rp.startAssertion(StartAssertionOptions.builder()
                .userHandle(userHandle)
                .userVerification(UserVerificationRequirement.REQUIRED)
                .timeout(durataSfida.toMillis())
                .build());
        try {
            return new SfidaPasskey(richiesta.toCredentialsGetJson(), richiesta.toJson(), accountId, null, scadenza());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Opzioni di conferma WebAuthn non serializzabili", e);
        }
    }

    @Override
    @Transactional
    public void concludiConferma(IdentitaAutenticata identita, SfidaPasskey sfida, String risposta) {
        UUID accountId = identita == null ? null : identita.accountId();
        if (accountId == null || !sfidaValida(sfida, accountId)) {
            throw nonRiuscito();
        }
        AssertionResult esito = verificaRisposta(sfida, risposta, ESITO_CONFERMA);
        String credentialId = esito.getCredential().getCredentialId().getBase64Url();
        // La libreria ha già legato la risposta allo user handle della sfida: qui si ricontrolla l'account.
        boolean dellAccount = passkey.findByCredentialId(credentialId)
                .filter(p -> accountId.equals(p.getAccountId())).isPresent();
        boolean attivo = accounts.findById(accountId).filter(AccountJpa::isAttivo).isPresent();
        if (!dellAccount || !attivo) {
            LOG.info("{} (causa=account)", ESITO_CONFERMA);
            throw nonRiuscito();
        }
        registraUso(esito, credentialId, ESITO_CONFERMA);
    }

    // ---------- supporto ----------

    /**
     * Verifica la risposta del dispositivo alla sfida: origine, contesto, firma, verifica dell'utente e contatore.
     * Qualunque rifiuto diventa {@code ACCESSO_NON_RIUSCITO}; il log riporta solo il tipo dell'errore.
     */
    private AssertionResult verificaRisposta(SfidaPasskey sfida, String risposta, String esitoNegativo) {
        if (risposta == null || risposta.length() > LUNGHEZZA_MAX_RISPOSTA) {
            throw nonRiuscito();
        }
        AssertionResult esito;
        try {
            AssertionRequest richiesta = AssertionRequest.fromJson(sfida.stato());
            var credenziale = PublicKeyCredential.parseAssertionResponseJson(risposta);
            if (!ContestoBrowserPasskey.primoLivello(credenziale.getResponse().getClientDataJSON())) {
                LOG.info("{} (causa=contesto-non-di-primo-livello)", esitoNegativo);
                throw nonRiuscito();
            }
            esito = rp.finishAssertion(FinishAssertionOptions.builder()
                    .request(richiesta).response(credenziale).build());
        } catch (IOException | AssertionFailedException e) {
            LOG.info("{} (causa={})", esitoNegativo, e.getClass().getSimpleName());
            throw nonRiuscito();
        } catch (RuntimeException e) {
            // Crypto.verifySignature (webauthn-server-core 2.9.0) avvolge in una RuntimeException generica una firma
            // che il JDK non sa leggere. Si intercetta solo quel caso; ogni altra eccezione (per esempio un guasto
            // del database) risale. Il messaggio non va nel log: contiene chiave pubblica, dati firmati e firma.
            if (!(e.getCause() instanceof GeneralSecurityException
                    || e.getCause() instanceof IllegalArgumentException)) {
                throw e;
            }
            LOG.info("{} (causa=firma-non-leggibile)", esitoNegativo);
            throw nonRiuscito();
        }
        if (!esito.isSuccess() || !esito.isSignatureCounterValid()) {
            throw nonRiuscito();
        }
        return esito;
    }

    /**
     * La libreria ha controllato il contatore letto all'inizio: l'aggiornamento è condizionato, così un uso
     * concorrente della stessa passkey non può far arretrare il valore (e il secondo viene respinto).
     */
    private void registraUso(AssertionResult esito, String credentialId, String esitoNegativo) {
        if (passkey.registraUso(credentialId, esito.getSignatureCount(), Instant.now(clock),
                esito.isBackupEligible(), esito.isBackedUp()) != 1) {
            LOG.info("{} (causa=contatore)", esitoNegativo);
            throw nonRiuscito();
        }
    }

    private AccountJpa accountAttivo(IdentitaAutenticata identita) {
        UUID id = identita == null ? null : identita.accountId();
        AccountJpa account = id == null ? null : accounts.findById(id).orElse(null);
        ControlloAccesso.richiedi(account != null && account.isAttivo(),
                "Gestione delle passkey riservata a un account attivo");
        return account;
    }

    /** La password dell'account va ripetuta a ogni registrazione o rimozione: la sessione da sola non basta. */
    private void confermaIdentita(AccountJpa account, String password) {
        String hash = account.getPasswordHash();
        if (!PoliticaPassword.confrontabile(password) || hash == null || !encoder.matches(password, hash)) {
            throw new PasskeyException(Motivo.CONFERMA_IDENTITA);
        }
    }

    /** Lo user handle è uno per account: assegnato in modo atomico la prima volta, poi sempre riletto. */
    private ByteArray userHandle(UUID accountId) {
        handles.creaSeAssente(accountId, nuovoUserHandle().getBase64Url());
        return handles.findById(accountId)
                .map(h -> CredenzialiWebAuthn.byteArray(h.getUserHandle()))
                .orElseThrow(() -> new IllegalStateException("User handle WebAuthn non disponibile"));
    }

    private boolean sfidaValida(SfidaPasskey sfida, UUID accountAtteso) {
        return sfida != null && Objects.equals(sfida.accountId(), accountAtteso)
                && sfida.scadenza().isAfter(Instant.now(clock));
    }

    private Instant scadenza() {
        return Instant.now(clock).plus(durataSfida);
    }

    private static String etichetta(String valore) {
        if (valore == null || valore.isBlank()) {
            throw new PasskeyException(Motivo.ETICHETTA_MANCANTE);
        }
        String nome = valore.strip();
        // La colonna conta caratteri, non unità UTF-16: un emoji vale 1.
        if (nome.codePointCount(0, nome.length()) > LUNGHEZZA_MAX_ETICHETTA
                || Testo.contieneCaratteriDiControllo(nome, Impaginazione.VIETATA)) {
            throw new PasskeyException(Motivo.ETICHETTA_NON_VALIDA);
        }
        return nome;
    }

    private static ByteArray nuovoUserHandle() {
        byte[] valore = new byte[LUNGHEZZA_USER_HANDLE];
        CASUALE.nextBytes(valore);
        return new ByteArray(valore);
    }

    private static PasskeyException nonRiuscito() {
        return new PasskeyException(Motivo.ACCESSO_NON_RIUSCITO);
    }

    private static PasskeyRegistrata vista(PasskeyJpa p) {
        return new PasskeyRegistrata(p.getId(), p.getEtichetta(), p.getCreataIl(), p.getUltimoUsoIl());
    }
}
