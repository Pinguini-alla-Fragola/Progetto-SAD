package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.TokenMonousoJpa;
import it.unina.picus.utenze.interno.persistenza.TokenMonousoRepository;

/**
 * Lettura e consumo dei link monouso (attivazione e recupero della password) con un solo ordine dei lock: prima
 * l'account del link, poi il link. Ogni servizio aggiunge solo i passi propri, come la scelta della password.
 * Va usato dentro la transazione del servizio, con l'orologio del servizio.
 */
final class ConsumoTokenMonouso {

    /** Perché un link non si può usare; ogni servizio lo traduce nella propria eccezione. */
    enum Rifiuto {
        /** Token assente o vuoto nell'indirizzo. */
        MANCANTE,
        /** Nessun link con questa impronta. */
        SCONOSCIUTO,
        /** L'account del link non esiste più. */
        SENZA_ACCOUNT,
        /** L'account non è nello stato richiesto dal link. */
        ACCOUNT_NON_IDONEO,
        /** Link scaduto o già usato. */
        SCADUTO_O_USATO
    }

    /**
     * Link valido, bloccato insieme al suo account fino alla fine della transazione.
     *
     * @param account account del link
     * @param token link non ancora consumato
     * @param ora istante letto dopo aver preso entrambi i lock
     */
    record LinkBloccato<T extends TokenMonousoJpa>(AccountJpa account, T token, Instant ora) {
    }

    private final AccountRepository accounts;
    private final Clock clock;

    ConsumoTokenMonouso(AccountRepository accounts, Clock clock) {
        this.accounts = accounts;
        this.clock = clock;
    }

    /**
     * Account del link, se il link si può ancora usare. Non prende lock: serve alle pagine che mostrano il modulo.
     *
     * @param tokenInChiaro token letto dall'indirizzo, può essere nullo
     * @param tokens link del tipo atteso
     * @param idoneo stato dell'account richiesto dal link
     */
    <T extends TokenMonousoJpa> Optional<AccountJpa> leggiValido(String tokenInChiaro,
            TokenMonousoRepository<T> tokens, Predicate<AccountJpa> idoneo) {
        if (tokenInChiaro == null || tokenInChiaro.isBlank()) {
            return Optional.empty();
        }
        Instant ora = Instant.now(clock);
        return tokens.findByTokenHash(TokenMonouso.impronta(tokenInChiaro.strip()))
                .filter(t -> !t.isUsato() && !t.isScaduto(ora))
                .flatMap(t -> accounts.findById(t.getAccountId()))
                .filter(idoneo);
    }

    /**
     * Blocca account e link e ne ricontrolla stato, uso e scadenza sotto lock. Il link non è ancora consumato: lo fa
     * {@link #consuma} dopo i controlli propri del servizio, così un errore lascia il link utilizzabile.
     *
     * <p>Si legge prima solo l'account del link: se il link fosse già caricato, la lettura con lock restituirebbe la
     * copia in memoria con lo stato di prima e un link appena usato o sostituito varrebbe una seconda volta.</p>
     *
     * @param tokenInChiaro token letto dall'indirizzo, può essere nullo
     * @param tokens link del tipo atteso
     * @param idoneo stato dell'account richiesto dal link
     * @param rifiuto eccezione del servizio per ogni causa di rifiuto
     */
    <T extends TokenMonousoJpa> LinkBloccato<T> blocca(String tokenInChiaro, TokenMonousoRepository<T> tokens,
            Predicate<AccountJpa> idoneo, Function<Rifiuto, ? extends RuntimeException> rifiuto) {
        if (tokenInChiaro == null || tokenInChiaro.isBlank()) {
            throw rifiuto.apply(Rifiuto.MANCANTE);
        }
        String impronta = TokenMonouso.impronta(tokenInChiaro.strip());
        UUID accountId = tokens.findAccountIdByTokenHash(impronta)
                .orElseThrow(() -> rifiuto.apply(Rifiuto.SCONOSCIUTO));
        AccountJpa account = accounts.findByIdForUpdate(accountId)
                .orElseThrow(() -> rifiuto.apply(Rifiuto.SENZA_ACCOUNT));
        T token = tokens.findByTokenHashForUpdate(impronta).orElseThrow(() -> rifiuto.apply(Rifiuto.SCONOSCIUTO));
        Instant ora = Instant.now(clock);
        if (!idoneo.test(account)) {
            throw rifiuto.apply(Rifiuto.ACCOUNT_NON_IDONEO);
        }
        if (token.isUsato() || token.isScaduto(ora)) {
            throw rifiuto.apply(Rifiuto.SCADUTO_O_USATO);
        }
        return new LinkBloccato<>(account, token, ora);
    }

    /** Segna il link come usato all'istante del blocco. */
    static <T extends TokenMonousoJpa> void consuma(LinkBloccato<T> link, TokenMonousoRepository<T> tokens) {
        link.token().segnaComeUsato(link.ora());
        tokens.saveAndFlush(link.token());
    }
}
