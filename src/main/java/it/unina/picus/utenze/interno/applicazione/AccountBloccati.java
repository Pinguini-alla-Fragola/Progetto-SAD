package it.unina.picus.utenze.interno.applicazione;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.TokenAttivazioneRepository;
import it.unina.picus.utenze.interno.persistenza.TokenRecuperoPasswordRepository;

/**
 * Punto unico in cui le operazioni del Banco sul ciclo di vita di un account (reinvio dell'invito, revoca,
 * riattivazione, cambio dell'email) prendono il lock dell'account e ne controllano ruolo e stato. L'ordine dei lock
 * resta sempre lo stesso: prima l'account, poi i suoi link e le sue passkey (BUG-001).
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class AccountBloccati {

    private final AccountRepository accounts;
    private final TokenAttivazioneRepository tokensAttivazione;
    private final TokenRecuperoPasswordRepository tokensRecupero;

    AccountBloccati(AccountRepository accounts, TokenAttivazioneRepository tokensAttivazione,
            TokenRecuperoPasswordRepository tokensRecupero) {
        this.accounts = accounts;
        this.tokensAttivazione = tokensAttivazione;
        this.tokensRecupero = tokensRecupero;
    }

    /**
     * Blocca l'account per un'operazione del Banco.
     *
     * @param accountId account su cui operare
     * @param ruolo ruolo che l'account deve avere
     * @param messaggioRuolo messaggio se il ruolo è diverso
     * @param statoAmmesso stato in cui l'operazione è consentita
     * @param messaggioStato messaggio se lo stato non lo consente
     * @return l'account, bloccato fino alla fine della transazione
     * @throws UtenzaNonTrovataException se l'identificativo manca o l'account non esiste
     * @throws OperazioneUtenzaNonConsentitaException se ruolo o stato non consentono l'operazione
     */
    AccountJpa perOperazione(UUID accountId, RuoloUtente ruolo, String messaggioRuolo,
            Predicate<AccountJpa> statoAmmesso, String messaggioStato) {
        Objects.requireNonNull(ruolo, "ruolo obbligatorio");
        if (accountId == null) {
            throw new UtenzaNonTrovataException("Identificativo account obbligatorio.");
        }
        AccountJpa account = accounts.findByIdForUpdate(accountId)
                .orElseThrow(() -> new UtenzaNonTrovataException("Account non trovato."));
        if (!account.haRuolo(ruolo)) {
            throw new OperazioneUtenzaNonConsentitaException(messaggioRuolo);
        }
        if (!statoAmmesso.test(account)) {
            throw new OperazioneUtenzaNonConsentitaException(messaggioStato);
        }
        return account;
    }

    /** Chiude i link di attivazione e di recupero password ancora validi, dopo il lock dell'account. */
    void invalidaLink(UUID accountId, Instant ora) {
        tokensAttivazione.invalidaTokenAttiviPerAccount(accountId, ora);
        tokensRecupero.invalidaTokenAttiviPerAccount(accountId, ora);
    }
}
