package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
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
 * Cambio dell'email di accesso di un'OPT o di un operatore. Il cambio e la chiusura dei link avvengono in una
 * transazione, sotto il lock dell'account preso per primo, come revoca, attivazione e recupero: un link preparato in
 * parallelo o parte prima del cambio e viene chiuso, o parte dopo e legge già il nuovo indirizzo. Il nuovo invito di un
 * account in attesa parte dopo il commit, senza tenere il lock durante l'invio.
 */
@Service
class ServizioCambioEmailAccount implements CambioEmailAccount {

    static final String CAMPO_EMAIL = "email";
    static final String STESSO_INDIRIZZO = "È già l'indirizzo di accesso di questo account.";
    /** L'email di un account del Banco non si cambia da qui. */
    private static final Set<RuoloUtente> MODIFICABILI = EnumSet.of(RuoloUtente.OPT, RuoloUtente.OPERATORE);

    private final AccountRepository accounts;
    private final TokenAttivazioneRepository tokensAttivazione;
    private final TokenRecuperoPasswordRepository tokensRecupero;
    private final ReinvioInvitoBanco reinvio;
    private final TransactionTemplate transazione;
    private final Clock clock;

    ServizioCambioEmailAccount(AccountRepository accounts, TokenAttivazioneRepository tokensAttivazione,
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
    public EmailCambiata cambia(IdentitaAutenticata attore, RuoloUtente ruolo, UUID accountId, String nuovaEmail) {
        RegoleAccessoUtenze.verificaBanco(attore);
        String email = ValidazioneAnagraficaOpt.email(nuovaEmail);
        StatoUtenza stato = transazione.execute(esecuzione -> sostituisci(ruolo, accountId, email));
        Esito invito = stato == StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE ? nuovoInvito(attore, ruolo, accountId) : null;
        return new EmailCambiata(accountId, email, stato, invito);
    }

    private StatoUtenza sostituisci(RuoloUtente ruolo, UUID accountId, String email) {
        AccountJpa account = nonRevocato(ruolo, accountId);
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
        tokensAttivazione.invalidaTokenAttiviPerAccount(accountId, ora);
        tokensRecupero.invalidaTokenAttiviPerAccount(accountId, ora);
        return account.getStato();
    }

    private AccountJpa nonRevocato(RuoloUtente ruolo, UUID accountId) {
        if (accountId == null) {
            throw new UtenzaNonTrovataException("Identificativo account obbligatorio.");
        }
        AccountJpa account = accounts.findByIdForUpdate(accountId)
                .orElseThrow(() -> new UtenzaNonTrovataException("Account non trovato."));
        if (!MODIFICABILI.contains(ruolo) || !account.haRuolo(ruolo)) {
            throw new OperazioneUtenzaNonConsentitaException(
                    "Il Banco cambia l'email di accesso solo alle organizzazioni partner e agli operatori.");
        }
        if (account.isRevocato()) {
            throw new OperazioneUtenzaNonConsentitaException(
                    "L'account è revocato: riattivalo prima di cambiare l'email di accesso.");
        }
        return account;
    }

    /** Un account attivato o revocato subito dopo il cambio non ha più bisogno del link: non se ne invia nessuno. */
    private Esito nuovoInvito(IdentitaAutenticata attore, RuoloUtente ruolo, UUID accountId) {
        try {
            return reinvio.reinvia(attore, accountId, ruolo);
        } catch (OperazioneUtenzaNonConsentitaException e) {
            return null;
        }
    }
}
