package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;
import it.unina.picus.utenze.interno.dominio.RegolaUnicita;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.TokenAttivazioneRepository;
import it.unina.picus.utenze.interno.persistenza.TokenRecuperoPasswordRepository;

/**
 * Cambio dell'email di accesso di un'OPT. Il cambio e la chiusura dei link avvengono in una transazione, sotto il
 * lock dell'account preso per primo, come revoca, attivazione e recupero: un link preparato in parallelo o parte prima
 * del cambio e viene chiuso, o parte dopo e legge già il nuovo indirizzo. Il nuovo invito di un'OPT in attesa parte
 * dopo il commit, senza tenere il lock durante l'invio.
 */
@Service
class ServizioCambioEmailOpt implements CambioEmailOpt {

    static final String CAMPO_EMAIL = "email";
    static final String STESSO_INDIRIZZO = "È già l'indirizzo di accesso di questa organizzazione.";

    private final AccountRepository accounts;
    private final TokenAttivazioneRepository tokensAttivazione;
    private final TokenRecuperoPasswordRepository tokensRecupero;
    private final ReinvioInvitoBanco reinvio;
    private final TransactionTemplate transazione;
    private final Clock clock;

    ServizioCambioEmailOpt(AccountRepository accounts, TokenAttivazioneRepository tokensAttivazione,
            TokenRecuperoPasswordRepository tokensRecupero, ReinvioInvitoBanco reinvio,
            PlatformTransactionManager transazioni, Clock clock) {
        this.accounts = accounts;
        this.tokensAttivazione = tokensAttivazione;
        this.tokensRecupero = tokensRecupero;
        this.reinvio = reinvio;
        this.transazione = new TransactionTemplate(transazioni);
        this.clock = clock;
    }

    @Override
    public EmailCambiata cambia(IdentitaAutenticata attore, UUID optId, String nuovaEmail) {
        RegoleAccessoUtenze.verificaBanco(attore);
        String email = ValidazioneAnagraficaOpt.email(nuovaEmail);
        StatoUtenza stato = transazione.execute(esecuzione -> sostituisci(optId, email));
        Esito invito = stato == StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE ? nuovoInvito(attore, optId) : null;
        return new EmailCambiata(optId, email, stato, invito);
    }

    private StatoUtenza sostituisci(UUID optId, String email) {
        AccountJpa account = optNonRevocata(optId);
        if (email.equalsIgnoreCase(account.getEmail())) {
            throw new DatiOptNonValidiException(CAMPO_EMAIL, STESSO_INDIRIZZO);
        }
        accounts.findByEmailIgnoreCase(email).ifPresent(altro -> {
            throw new EmailNonDisponibileException(altro.isRevocato()
                    ? RegolaUnicita.EMAIL_DI_ACCOUNT_REVOCATO : ConflittiAnagraficaOpt.EMAIL_GIA_USATA);
        });
        account.cambiaEmail(email);
        try {
            accounts.flush();
        } catch (DataIntegrityViolationException e) {
            // Un altro account ha preso lo stesso indirizzo nello stesso momento: lo dice l'indice unico.
            throw new EmailNonDisponibileException(ConflittiAnagraficaOpt.EMAIL_GIA_USATA);
        }
        Instant ora = Instant.now(clock);
        tokensAttivazione.invalidaTokenAttiviPerAccount(optId, ora);
        tokensRecupero.invalidaTokenAttiviPerAccount(optId, ora);
        return account.getStato();
    }

    private AccountJpa optNonRevocata(UUID optId) {
        if (optId == null) {
            throw new UtenzaNonTrovataException("Identificativo account obbligatorio.");
        }
        AccountJpa account = accounts.findByIdForUpdate(optId)
                .orElseThrow(() -> new UtenzaNonTrovataException("Account non trovato."));
        if (!account.haRuolo(RuoloUtente.OPT)) {
            throw new OperazioneUtenzaNonConsentitaException(
                    "Il Banco cambia l'email di accesso solo alle organizzazioni partner.");
        }
        if (account.isRevocato()) {
            throw new OperazioneUtenzaNonConsentitaException(
                    "L'account è revocato: riattivalo prima di cambiare l'email di accesso.");
        }
        return account;
    }

    /** Un'OPT attivata o revocata subito dopo il cambio non ha più bisogno del link: non se ne invia nessuno. */
    private Esito nuovoInvito(IdentitaAutenticata attore, UUID optId) {
        try {
            return reinvio.reinvia(attore, optId, RuoloUtente.OPT);
        } catch (OperazioneUtenzaNonConsentitaException e) {
            return null;
        }
    }
}
