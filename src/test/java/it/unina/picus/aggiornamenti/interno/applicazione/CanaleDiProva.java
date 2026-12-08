package it.unina.picus.aggiornamenti.interno.applicazione;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Canale che annota gli eventi ricevuti, uno per riga nell'ordine di scrittura, le scritture tentate e la chiusura.
 * Può fermare la prima scrittura fino a {@link #sblocca()}, per accumulare eventi mentre un invio è in corso, o
 * fallire a ogni scrittura, per un errore di rete o dell'applicazione.
 */
public final class CanaleDiProva implements Canale {

    private static final Duration ATTESA = Duration.ofSeconds(5);

    private final BlockingQueue<Messaggio> ricevuti = new LinkedBlockingQueue<>();
    private final CountDownLatch chiuso = new CountDownLatch(1);
    private final CountDownLatch inScrittura = new CountDownLatch(1);
    private volatile CountDownLatch blocco = new CountDownLatch(0);
    private final AtomicInteger scritture = new AtomicInteger();
    private volatile boolean guasto;
    private volatile boolean difettoso;

    /** Ferma la prossima scrittura finché il test non chiama {@link #sblocca()}. */
    public CanaleDiProva bloccato() {
        blocco = new CountDownLatch(1);
        return this;
    }

    /** Ogni scrittura fallisce, come con un browser non più raggiungibile. */
    public CanaleDiProva guasto() {
        guasto = true;
        return this;
    }

    /** Ogni scrittura fallisce con un errore che non è di rete, come un evento che non si sa scrivere. */
    public CanaleDiProva difettoso() {
        difettoso = true;
        return this;
    }

    public void sblocca() {
        blocco.countDown();
    }

    /** Attende che una scrittura sia iniziata, quindi che un invio sia in corso. */
    public void attendiScrittura() throws InterruptedException {
        if (!inScrittura.await(ATTESA.toMillis(), TimeUnit.MILLISECONDS)) {
            throw new AssertionError("Nessuna scrittura iniziata");
        }
    }

    @Override
    public void invia(List<Messaggio> messaggi) throws IOException {
        scritture.incrementAndGet();
        inScrittura.countDown();
        try {
            blocco.await(ATTESA.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrotto) {
            Thread.currentThread().interrupt();
            throw new IOException(interrotto);
        }
        if (guasto) {
            throw new IOException("browser non raggiungibile");
        }
        if (difettoso) {
            throw new IllegalStateException("evento non scrivibile");
        }
        ricevuti.addAll(messaggi);
    }

    @Override
    public void chiudi() {
        chiuso.countDown();
    }

    /** Il prossimo evento, entro qualche secondo. */
    public Messaggio prossimo() throws InterruptedException {
        Messaggio messaggio = ricevuti.poll(ATTESA.toMillis(), TimeUnit.MILLISECONDS);
        if (messaggio == null) {
            throw new AssertionError("Nessun evento ricevuto");
        }
        return messaggio;
    }

    /** I prossimi {@code quanti} eventi, nell'ordine di scrittura. */
    public List<Messaggio> prossimi(int quanti) throws InterruptedException {
        List<Messaggio> messaggi = new ArrayList<>();
        for (int i = 0; i < quanti; i++) {
            messaggi.add(prossimo());
        }
        return messaggi;
    }

    /** Gli eventi arrivati entro {@code attesa}, senza pretenderne alcuno. */
    public List<Messaggio> arrivatiEntro(Duration attesa) throws InterruptedException {
        List<Messaggio> messaggi = new ArrayList<>();
        Messaggio messaggio = ricevuti.poll(attesa.toMillis(), TimeUnit.MILLISECONDS);
        while (messaggio != null) {
            messaggi.add(messaggio);
            messaggio = ricevuti.poll(attesa.toMillis(), TimeUnit.MILLISECONDS);
        }
        return messaggi;
    }

    public boolean chiuso() throws InterruptedException {
        return chiuso.await(ATTESA.toMillis(), TimeUnit.MILLISECONDS);
    }

    public boolean apertoAncora() {
        return chiuso.getCount() == 1;
    }

    /** Scritture tentate, riuscite o no. */
    public int scritture() {
        return scritture.get();
    }
}
