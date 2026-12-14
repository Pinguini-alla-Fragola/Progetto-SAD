package it.unina.picus.agenti.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/**
 * Limiti delle chiamate degli assistenti per account o indirizzo IP: soglia al minuto e {@value #IN_PARALLELO}
 * insieme. Un assistente che va in ciclo non rallenta PICUS per gli altri. I contatori vivono in memoria, come il
 * resto dei limitatori di PICUS, che gira in una sola istanza.
 */
final class LimitiChiamate<K> {

    static final int PER_MINUTO = 60;
    static final int IN_PARALLELO = 4;
    /** Chiamate in corso per tutti gli account insieme: un picco di molti account non ferma il resto di PICUS. */
    static final int IN_TOTALE = 20;
    private static final Duration FINESTRA = Duration.ofMinutes(1);
    private static final int MASSIMO_ACCOUNT = 10_000;

    private final Clock clock;
    private final Map<K, Contatore> contatori = new ConcurrentHashMap<>();

    private final int perMinuto;
    private final Semaphore totali;

    LimitiChiamate(Clock clock) {
        this(clock, PER_MINUTO);
    }

    LimitiChiamate(Clock clock, int perMinuto) {
        this(clock, perMinuto, IN_TOTALE);
    }

    LimitiChiamate(Clock clock, int perMinuto, int inTotale) {
        this.perMinuto = perMinuto;
        this.clock = clock;
        this.totali = new Semaphore(inTotale);
    }

    /**
     * Prenota una chiamata per l'account.
     *
     * @param account account che chiama
     * @return il permesso da restituire a fine chiamata; vuoto se l'account ha superato un limite o PICUS ha già
     *         {@value #IN_TOTALE} chiamate in corso
     */
    Optional<Permesso> prenota(K account) {
        if (!totali.tryAcquire()) {
            return Optional.empty();
        }
        Optional<Permesso> permesso = prenotaPerAccount(account);
        if (permesso.isEmpty()) {
            totali.release();
            return permesso;
        }
        return Optional.of(() -> {
            permesso.get().rilascia();
            totali.release();
        });
    }

    private Optional<Permesso> prenotaPerAccount(K account) {
        Instant adesso = clock.instant();
        if (contatori.size() >= MASSIMO_ACCOUNT && !contatori.containsKey(account)) {
            contatori.values().removeIf(contatore -> contatore.inattivo(adesso));
            if (contatori.size() >= MASSIMO_ACCOUNT) {
                return Optional.empty();
            }
        }
        Contatore contatore = contatori.computeIfAbsent(account, chiave -> new Contatore());
        if (!contatore.inParallelo.tryAcquire()) {
            return Optional.empty();
        }
        if (!contatore.conta(adesso, perMinuto)) {
            contatore.inParallelo.release();
            return Optional.empty();
        }
        return Optional.of(contatore.inParallelo::release);
    }

    /**
     * @param account account che ha superato un limite
     * @return secondi dopo cui riprovare
     */
    long attesaSecondi(K account) {
        Contatore contatore = contatori.get(account);
        Instant adesso = clock.instant();
        if (contatore == null || !contatore.esaurito(adesso, perMinuto)) {
            return 1;
        }
        return Math.max(1, contatore.secondiAllaFine(adesso));
    }

    /** Permesso di una chiamata in corso. */
    @FunctionalInterface
    interface Permesso {
        /** Restituisce il posto della chiamata. */
        void rilascia();
    }

    private static final class Contatore {

        private final Semaphore inParallelo = new Semaphore(IN_PARALLELO);
        private Instant inizio = Instant.EPOCH;
        private int chiamate;

        synchronized boolean conta(Instant adesso, int massimo) {
            if (!adesso.isBefore(inizio.plus(FINESTRA))) {
                inizio = adesso;
                chiamate = 0;
            }
            if (chiamate >= massimo) {
                return false;
            }
            chiamate++;
            return true;
        }

        synchronized boolean esaurito(Instant adesso, int massimo) {
            return adesso.isBefore(inizio.plus(FINESTRA)) && chiamate >= massimo;
        }

        synchronized long secondiAllaFine(Instant adesso) {
            return Duration.between(adesso, inizio.plus(FINESTRA)).toSeconds() + 1;
        }

        synchronized boolean inattivo(Instant adesso) {
            return inParallelo.availablePermits() == IN_PARALLELO && !adesso.isBefore(inizio.plus(FINESTRA));
        }
    }
}
