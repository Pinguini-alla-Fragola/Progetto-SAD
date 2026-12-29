package it.unina.picus.utenze.interno.applicazione;

import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lavoro in secondo piano delle richieste fatte senza sessione che mandano un link per email (recupero della
 * password, nuovo link di attivazione). La usano anche gli avvisi di sicurezza ({@link AvvisiCambioCredenziali}), che
 * partono dopo un'operazione già conclusa: se la coda è piena si perde solo l'avviso.
 *
 * <p>La richiesta accoda il lavoro e ritorna subito, così la risposta ha gli stessi tempi per ogni indirizzo. Il
 * lavoro gira su un esecutore con pochi thread e una coda limitata: un server di posta lento non può far crescere la
 * coda senza limite né ritardare le altre attività dell'applicazione. A coda piena la richiesta è rifiutata, e la
 * risposta è la stessa per ogni indirizzo, perché dipende dal carico e non dall'account. Ogni rifiuto è contato e
 * scritto nel log; un errore del lavoro resta in secondo piano e nel log ha solo il tipo, mai l'indirizzo.</p>
 */
final class CodaRichiesteAnonime {

    private static final Logger LOG = LoggerFactory.getLogger(CodaRichiesteAnonime.class);
    private static final long ATTESA_CHIUSURA_SECONDI = 10;

    private final String richiesta;
    private final Executor esecutore;
    private final AtomicLong rifiutate = new AtomicLong();

    /**
     * @param richiesta descrizione della richiesta per il log, per esempio «Richiesta di recupero password»
     * @param esecutore esecutore del lavoro; a coda piena deve rifiutarlo con {@link RejectedExecutionException}
     */
    CodaRichiesteAnonime(String richiesta, Executor esecutore) {
        this.richiesta = Objects.requireNonNull(richiesta);
        this.esecutore = Objects.requireNonNull(esecutore);
    }

    /** Pochi thread fissi e coda a capacità fissa: a coda piena {@code execute} rifiuta il lavoro. */
    static ExecutorService nuovoEsecutore(String nomeThread, int thread, int capacitaCoda) {
        AtomicInteger numero = new AtomicInteger();
        return new ThreadPoolExecutor(thread, thread, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(capacitaCoda),
                lavoro -> {
                    Thread t = new Thread(lavoro, nomeThread + "-" + numero.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    /**
     * Accoda il lavoro e ritorna senza attenderne l'esito.
     *
     * @return falso se la coda è piena e il lavoro non è stato preso in carico
     */
    boolean accoda(Runnable lavoro) {
        Objects.requireNonNull(lavoro);
        try {
            esecutore.execute(() -> esegui(lavoro));
            return true;
        } catch (RejectedExecutionException e) {
            LOG.warn("{} rifiutata: coda piena (richieste rifiutate finora: {})", richiesta, rifiutate.incrementAndGet());
            return false;
        }
    }

    private void esegui(Runnable lavoro) {
        try {
            lavoro.run();
        } catch (RuntimeException e) {
            LOG.warn("{} non elaborata (causa={})", richiesta, e.getClass().getSimpleName());
        }
    }

    /** Alla chiusura dell'applicazione lascia finire il lavoro già accodato, per poco tempo. */
    void chiudi() {
        if (esecutore instanceof ExecutorService servizio) {
            servizio.shutdown();
            try {
                if (!servizio.awaitTermination(ATTESA_CHIUSURA_SECONDI, TimeUnit.SECONDS)) {
                    servizio.shutdownNow();
                }
            } catch (InterruptedException e) {
                servizio.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }
}
