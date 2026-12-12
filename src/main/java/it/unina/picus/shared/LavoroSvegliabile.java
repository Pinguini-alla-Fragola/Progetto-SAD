package it.unina.picus.shared;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lavoro su una coda persistita che parte quando qualcuno accoda, invece di interrogare il database a intervalli
 * brevi. Il modulo lo sveglia dopo il commit di chi accoda (per esempio con un {@code @TransactionalEventListener}):
 * il lavoro gira su un thread virtuale, quindi trova le righe e non rallenta la richiesta. Un controllo periodico raro
 * lo sveglia per i nuovi tentativi e per quanto accodato prima di un riavvio.
 *
 * <p>Gira al massimo un giro alla volta: le sveglie che arrivano durante un giro ne chiedono uno solo in più, che
 * riparte appena finisce quello corrente. Un giro che si ferma al suo limite di righe ne chiede subito un altro, così
 * la coda si svuota senza aspettare il controllo periodico.</p>
 */
public final class LavoroSvegliabile {

    private static final Logger LOG = LoggerFactory.getLogger(LavoroSvegliabile.class);
    private static final Duration ATTESA_ALLA_CHIUSURA = Duration.ofSeconds(5);

    private static final int FERMO = 0;
    private static final int IN_CORSO = 1;
    private static final int DA_RIPETERE = 2;

    /** Giri in corso in tutti i lavori della JVM, dalla sveglia accettata alla fine dell'ultimo giro ripetuto. */
    private static final AtomicInteger GIRI_IN_CORSO = new AtomicInteger();

    private final String nome;
    private final BooleanSupplier giro;
    private final ExecutorService esecuzioni;
    private final AtomicInteger stato = new AtomicInteger(FERMO);

    /**
     * Prepara il lavoro, fermo finché qualcuno non lo sveglia.
     *
     * @param nome nome del lavoro, usato per i thread e nei log
     * @param giro un giro sulla coda: vero se si è fermato al limite di righe e la coda può averne altre. Le
     *         eccezioni si annotano e non fermano le sveglie successive
     */
    public LavoroSvegliabile(String nome, BooleanSupplier giro) {
        this(nome, giro, Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name(nome + "-", 0).factory()));
    }

    /** Per i test: i giri partono sull'esecutore indicato, per esempio uno che li esegue quando il test lo chiede. */
    LavoroSvegliabile(String nome, BooleanSupplier giro, ExecutorService esecuzioni) {
        this.nome = Objects.requireNonNull(nome);
        this.giro = Objects.requireNonNull(giro);
        this.esecuzioni = Objects.requireNonNull(esecuzioni);
    }

    /** Vero se il lavoro non ha giri in corso né chiesti. */
    boolean fermo() {
        return stato.get() == FERMO;
    }

    /**
     * Vero se nessun lavoro della JVM ha un giro in corso: i test lo aspettano prima di cancellare i dati, così un
     * giro partito nel test precedente non scrive su tabelle già svuotate.
     */
    static boolean nessunGiroInCorso() {
        return GIRI_IN_CORSO.get() == 0;
    }

    /** Fa partire il lavoro ora, o chiede un altro giro se è già in corso. */
    public void sveglia() {
        // Il contatore sale prima che lo stato passi a «in corso»: chi legge nessunGiroInCorso() non vede mai un
        // giro già accettato ma non ancora contato. Se la sveglia si riunisce a un giro esistente, si annulla.
        GIRI_IN_CORSO.incrementAndGet();
        if (stato.getAndUpdate(attuale -> attuale == FERMO ? IN_CORSO : DA_RIPETERE) != FERMO) {
            GIRI_IN_CORSO.decrementAndGet();
            return;
        }
        try {
            esecuzioni.execute(this::esegui);
        } catch (RejectedExecutionException chiuso) {
            stato.set(FERMO);
            GIRI_IN_CORSO.decrementAndGet();
        }
    }

    /**
     * Non accetta altre sveglie e interrompe il giro in corso, se non finisce entro pochi secondi: le righe
     * prenotate tornano disponibili alla scadenza della prenotazione.
     */
    public void chiudi() {
        esecuzioni.shutdown();
        try {
            if (!esecuzioni.awaitTermination(ATTESA_ALLA_CHIUSURA.toMillis(), TimeUnit.MILLISECONDS)) {
                interrompi();
            }
        } catch (InterruptedException interrotto) {
            interrompi();
            Thread.currentThread().interrupt();
        }
    }

    /** I giri accettati ma mai partiti non finiranno più: escono subito dal conteggio. */
    private void interrompi() {
        GIRI_IN_CORSO.addAndGet(-esecuzioni.shutdownNow().size());
    }

    private void esegui() {
        try {
            do {
                stato.set(IN_CORSO);
                if (giro()) {
                    stato.compareAndSet(IN_CORSO, DA_RIPETERE);
                }
            } while (!stato.compareAndSet(IN_CORSO, FERMO) && !esecuzioni.isShutdown());
        } finally {
            GIRI_IN_CORSO.decrementAndGet();
        }
    }

    private boolean giro() {
        try {
            return giro.getAsBoolean();
        } catch (RuntimeException errore) {
            LOG.warn("Giro del lavoro {} interrotto da un errore: riparte alla prossima sveglia", nome, errore);
            return false;
        }
    }
}
