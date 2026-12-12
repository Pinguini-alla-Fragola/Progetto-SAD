package it.unina.picus.aggiornamenti.interno.applicazione;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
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

    /** Le scritture riuscite, ciascuna con gli eventi di un lotto. */
    private final BlockingQueue<List<Messaggio>> lotti = new LinkedBlockingQueue<>();
    /** Eventi di un lotto già tolto dalla coda e non ancora letti dal test, che legge da un solo thread. */
    private final Deque<Messaggio> daLeggere = new ArrayDeque<>();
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
        lotti.add(List.copyOf(messaggi));
    }

    @Override
    public void chiudi() {
        chiuso.countDown();
    }

    /** Il prossimo evento, entro qualche secondo. */
    public Messaggio prossimo() throws InterruptedException {
        Messaggio messaggio = prossimoEntro(ATTESA);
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
        Messaggio messaggio = prossimoEntro(attesa);
        while (messaggio != null) {
            messaggi.add(messaggio);
            messaggio = prossimoEntro(attesa);
        }
        return messaggi;
    }

    /**
     * Gli eventi accodati alla connessione prima di questa chiamata, senza finestre di tempo: accoda un recinto e legge
     * fino al lotto che lo contiene. Il recinto è l'evento {@code pronto}, che non si fonde con gli altri: il lotto
     * estratto dopo averlo accodato lo contiene sempre, insieme a tutto quello che era ancora in attesa. Il recinto
     * non compare negli eventi restituiti.
     *
     * @param connessione la connessione aperta su questo canale
     */
    public List<Messaggio> arrivatiFinoAlRecinto(Connessione connessione) throws InterruptedException {
        connessione.accodaPronto();
        List<Messaggio> messaggi = new ArrayList<>(daLeggere);
        daLeggere.clear();
        while (true) {
            List<Messaggio> lotto = lotti.poll(ATTESA.toMillis(), TimeUnit.MILLISECONDS);
            if (lotto == null) {
                throw new AssertionError("Recinto non arrivato");
            }
            if (lotto.contains(Messaggio.PRONTO)) {
                List<Messaggio> senzaRecinto = new ArrayList<>(lotto);
                senzaRecinto.remove(Messaggio.PRONTO);
                messaggi.addAll(senzaRecinto);
                return messaggi;
            }
            messaggi.addAll(lotto);
        }
    }

    private Messaggio prossimoEntro(Duration attesa) throws InterruptedException {
        if (daLeggere.isEmpty()) {
            List<Messaggio> lotto = lotti.poll(attesa.toMillis(), TimeUnit.MILLISECONDS);
            if (lotto == null) {
                return null;
            }
            daLeggere.addAll(lotto);
        }
        return daLeggere.poll();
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
