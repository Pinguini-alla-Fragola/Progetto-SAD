package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.utenze.api.AccountAggiornato;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;
import it.unina.picus.utenze.interno.dominio.RegolaUnicita;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;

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
    private static final String SOLO_OPT_E_OPERATORI =
            "Il Banco cambia l'email di accesso solo alle organizzazioni partner e agli operatori.";

    private final AccountRepository accounts;
    private final AccountBloccati bloccati;
    private final ReinvioInvitoBanco reinvio;
    private final TransactionTemplate transazione;
    private final ApplicationEventPublisher eventi;
    private final Clock clock;

    ServizioCambioEmailAccount(AccountRepository accounts, AccountBloccati bloccati, ReinvioInvitoBanco reinvio,
            PlatformTransactionManager transazioni, ApplicationEventPublisher eventi, Clock clock) {
        this.accounts = accounts;
        this.bloccati = bloccati;
        this.reinvio = reinvio;
        this.transazione = new TransactionTemplate(transazioni);
        this.eventi = eventi;
        this.clock = clock;
    }

    @Override
    public EmailCambiata cambia(IdentitaAutenticata attore, RuoloUtente ruolo, UUID accountId, String nuovaEmail) {
        RegoleAccessoUtenze.verificaBanco(attore);
        String email = ValidazioneAnagraficaOpt.email(nuovaEmail);
        StatoUtenza stato = transazione.execute(esecuzione -> sostituisci(ruolo, accountId, email));
        // Un account attivato o revocato subito dopo il cambio non ha più bisogno del link: non se ne invia nessuno.
        Esito invito = stato == StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE
                ? reinvio.reinviaSeInAttesa(attore, accountId, ruolo) : null;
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
        String precedente = account.getEmail();
        account.cambiaEmail(email);
        try {
            accounts.flush();
        } catch (DataIntegrityViolationException e) {
            // Un altro account ha preso lo stesso indirizzo nello stesso momento: lo dice l'indice unico.
            throw new EmailNonDisponibileException(ConflittiAnagraficaOpt.EMAIL_GIA_USATA);
        }
        bloccati.invalidaLink(accountId, Instant.now(clock));
        eventi.publishEvent(new AccountAggiornato(accountId));
        // Solo chi ha già attivato l'account usava il vecchio indirizzo per entrare: a lui va l'avviso.
        if (account.isAttivo()) {
            eventi.publishEvent(new CambioCredenziali(precedente, AvvisoSicurezza.EMAIL_CAMBIATA));
        }
        return account.getStato();
    }

    private AccountJpa nonRevocato(RuoloUtente ruolo, UUID accountId) {
        AccountJpa account = bloccati.perOperazione(accountId, ruolo, SOLO_OPT_E_OPERATORI,
                a -> !a.isRevocato(), "L'account è revocato: riattivalo prima di cambiare l'email di accesso.");
        if (!MODIFICABILI.contains(ruolo)) {
            throw new OperazioneUtenzaNonConsentitaException(SOLO_OPT_E_OPERATORI);
        }
        return account;
    }
}
