package it.unina.picus.stato.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * US-295 · Servizio monitorato simulato dall'esterno: un endpoint di health HTTP su una porta libera di
 * {@code 127.0.0.1}, da indicare al servizio di stato con le variabili pubbliche {@code STATO_*_URL}. Ogni istanza ha
 * la sua porta, così le prove non condividono nulla. Il comportamento segue le regole documentate in
 * {@code docs/altro/pagina-stato-servizi.md}: 2xx disponibile, 429 o risposta positiva di almeno due secondi degradato,
 * altri codici ed errori di connessione indisponibile.
 */
final class ComponenteFinto implements AutoCloseable {
    /**
     * Loopback IPv4 esplicito per il bind, per la porta libera del caso {@link Comportamento#SPENTO} e per l'URI
     * passato alla sonda: {@code getLoopbackAddress()} può restituire {@code ::1} quando la JVM preferisce IPv6, e
     * il monitor contatterebbe un indirizzo diverso da quello in ascolto.
     */
    private static final String HOST = "127.0.0.1";
    private static final InetAddress LOOPBACK_IPV4 = loopbackIpv4();
    /** Oltre la soglia documentata di due secondi, entro il timeout documentato di quattro. */
    private static final Duration RITARDO_LENTO = Duration.ofMillis(2_500);
    /** Trattenuta massima di una risposta: il monitor smette comunque di attendere dopo quattro secondi. */
    private static final Duration TRATTENUTA_MASSIMA = Duration.ofSeconds(10);
    private static final byte[] SALUTE = "{\"status\":\"UP\"}".getBytes(StandardCharsets.UTF_8);

    /** Come risponde l'endpoint di health simulato. */
    enum Comportamento {
        /** 200 subito. */
        OPERATIVO,
        /** 200 dopo due secondi e mezzo. */
        LENTO,
        /** 429 subito. */
        TROPPE_RICHIESTE,
        /** 503 subito. */
        ERRORE,
        /** Nessun processo sulla porta: connessione rifiutata. */
        SPENTO
    }

    private final Comportamento comportamento;
    private final HttpServer server;
    private final ExecutorService esecutore;
    private final URI indirizzo;
    private final AtomicInteger richieste = new AtomicInteger();
    private final CountDownLatch richiestaRicevuta = new CountDownLatch(1);
    private final CountDownLatch rilascio;

    private ComponenteFinto(Comportamento comportamento, boolean trattenuto) {
        this.comportamento = comportamento;
        this.rilascio = new CountDownLatch(trattenuto ? 1 : 0);
        if (comportamento == Comportamento.SPENTO) {
            this.server = null;
            this.esecutore = null;
            this.indirizzo = URI.create("http://" + HOST + ":" + portaLibera() + "/health");
            return;
        }
        try {
            this.server = HttpServer.create(new InetSocketAddress(LOOPBACK_IPV4, 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException("Componente simulato non avviato", e);
        }
        this.esecutore = Executors.newCachedThreadPool();
        server.setExecutor(esecutore);
        server.createContext("/health", this::rispondi);
        server.start();
        this.indirizzo = URI.create("http://" + HOST + ":" + server.getAddress().getPort() + "/health");
    }

    static ComponenteFinto avvia(Comportamento comportamento) {
        return new ComponenteFinto(comportamento, false);
    }

    /**
     * Componente operativo che trattiene la prima risposta finché la prova non chiama {@link #rilascia()}: il ciclo
     * di rilevazione resta aperto e la prova sa con certezza che nessuna rilevazione è ancora conclusa.
     */
    static ComponenteFinto trattenuto() {
        return new ComponenteFinto(Comportamento.OPERATIVO, true);
    }

    private void rispondi(HttpExchange scambio) throws IOException {
        try (scambio) {
            richieste.incrementAndGet();
            richiestaRicevuta.countDown();
            attendi(rilascio, TRATTENUTA_MASSIMA);
            int codice = switch (comportamento) {
                case OPERATIVO -> 200;
                case LENTO -> {
                    attendi(new CountDownLatch(1), RITARDO_LENTO);
                    yield 200;
                }
                case TROPPE_RICHIESTE -> 429;
                case ERRORE -> 503;
                case SPENTO -> throw new IllegalStateException("Un componente spento non risponde");
            };
            scambio.getResponseHeaders().add("Content-Type", "application/json");
            scambio.sendResponseHeaders(codice, SALUTE.length);
            scambio.getResponseBody().write(SALUTE);
        } catch (IOException e) {
            // Il monitor ha già chiuso la connessione per timeout: nulla da rispondere.
        }
    }

    private static void attendi(CountDownLatch segnale, Duration massimo) {
        try {
            segnale.await(massimo.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Indirizzo di health da passare al servizio di stato. */
    URI indirizzo() {
        return indirizzo;
    }

    Comportamento comportamento() {
        return comportamento;
    }

    /** Richieste di health ricevute dall'avvio. */
    int richieste() {
        return richieste.get();
    }

    /** Attende che il monitor interroghi questo componente. */
    boolean attendiRichiesta(Duration massimo) throws InterruptedException {
        return richiestaRicevuta.await(massimo.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Lascia partire la risposta trattenuta. */
    void rilascia() {
        rilascio.countDown();
    }

    @Override
    public void close() {
        rilascia();
        if (server != null) {
            server.stop(0);
            esecutore.shutdownNow();
        }
    }

    private static InetAddress loopbackIpv4() {
        try {
            return InetAddress.getByAddress(HOST, new byte[] {127, 0, 0, 1});
        } catch (java.net.UnknownHostException e) {
            throw new IllegalStateException("Indirizzo IPv4 di loopback non valido", e);
        }
    }

    /** Porta appena liberata: le connessioni sono rifiutate subito invece di attendere un timeout. */
    private static int portaLibera() {
        try (ServerSocket socket = new ServerSocket(0, 1, LOOPBACK_IPV4)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException("Nessuna porta libera", e);
        }
    }
}
