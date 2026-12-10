package it.unina.picus.richieste.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Servizio RizzoPII simulato sulla rete locale, uno solo per processo, per le classi che provano l'oscuramento delle
 * descrizioni su PostgreSQL.
 *
 * <p>Le classi lo collegano al contesto con {@code @Import(RizzoPiiDiProva.Configurazione.class)}: stesso
 * indirizzo e stesso timeout per tutte, così condividono un solo contesto Spring. Il server parte al primo uso e resta
 * acceso fino alla fine della JVM, come il contesto che lo usa; ogni test lo riporta allo stato di partenza con
 * {@link #azzera(String)}.</p>
 */
final class RizzoPiiDiProva {

    /** Timeout del servizio nei test: basso, così il caso del modello lento dura poco. */
    static final Duration TIMEOUT = Duration.ofSeconds(1);

    /** Come risponde il servizio simulato a {@code POST /analyze}. */
    enum Comportamento {
        /** Risponde subito con lo stato e il corpo impostati. */
        RISPONDE,
        /** Risponde dopo il {@linkplain #ritardo(Duration) ritardo}, oltre il timeout configurato. */
        LENTO,
        /** Dichiara un corpo più lungo di quello che invia e chiude la connessione. */
        INTERROTTO
    }

    /** Ritardo della risposta {@link Comportamento#LENTO} se il test non ne sceglie un altro. */
    private static final Duration RITARDO_INIZIALE = Duration.ofMillis(1_500);

    /** {@code 127.0.0.1} senza risoluzione dei nomi: il loopback scelto dalla JVM potrebbe essere {@code ::1}. */
    private static final InetAddress LOOPBACK_IPV4 = loopbackIpv4();
    private static final AtomicReference<Comportamento> COMPORTAMENTO = new AtomicReference<>(Comportamento.RISPONDE);
    private static final AtomicReference<Duration> RITARDO = new AtomicReference<>(RITARDO_INIZIALE);
    private static final AtomicInteger STATO = new AtomicInteger(200);
    private static final AtomicInteger STATO_SALUTE = new AtomicInteger(200);
    private static final AtomicReference<String> CORPO = new AtomicReference<>("");
    private static final List<String> RICEVUTI = new CopyOnWriteArrayList<>();
    private static final ExecutorService ESECUTORE = Executors.newCachedThreadPool(compito -> {
        Thread thread = new Thread(compito, "oscuramento-di-prova");
        thread.setDaemon(true);
        return thread;
    });
    private static final HttpServer SERVIZIO = avviaServizio();

    private RizzoPiiDiProva() {
    }

    /** Collega il contesto al servizio simulato: indirizzo e timeout uguali per tutte le classi. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Configurazione {

        @Bean
        static DynamicPropertyRegistrar rizzoPiiDiProva() {
            return proprieta -> {
                proprieta.add("picus.oscuramento.url", RizzoPiiDiProva::indirizzo);
                proprieta.add("picus.oscuramento.timeout", TIMEOUT::toString);
            };
        }
    }

    static String indirizzo() {
        return "http://" + LOOPBACK_IPV4.getHostAddress() + ":" + SERVIZIO.getAddress().getPort();
    }

    /** Torna allo stato di partenza: risponde subito con {@code 200} e {@code corpo}, salute {@code 200}. */
    static void azzera(String corpo) {
        COMPORTAMENTO.set(Comportamento.RISPONDE);
        RITARDO.set(RITARDO_INIZIALE);
        STATO.set(200);
        STATO_SALUTE.set(200);
        CORPO.set(corpo);
        RICEVUTI.clear();
    }

    static void comportamento(Comportamento comportamento) {
        COMPORTAMENTO.set(comportamento);
    }

    /** Ritardo della risposta {@link Comportamento#LENTO}. */
    static void ritardo(Duration ritardo) {
        RITARDO.set(ritardo);
    }

    /** Stato HTTP delle risposte di {@code /analyze}. */
    static void stato(int stato) {
        STATO.set(stato);
    }

    /** Stato HTTP delle risposte di {@code /health}. */
    static void statoSalute(int stato) {
        STATO_SALUTE.set(stato);
    }

    /** Corpo delle risposte di {@code /analyze}. */
    static void corpo(String corpo) {
        CORPO.set(corpo);
    }

    /** Corpi ricevuti da {@code /analyze}, nell'ordine di arrivo. */
    static List<String> ricevuti() {
        return RICEVUTI;
    }

    /** L'ultimo corpo ricevuto da {@code /analyze}, oppure {@code null} se il servizio non è stato chiamato. */
    static String ultimoRicevuto() {
        return RICEVUTI.isEmpty() ? null : RICEVUTI.getLast();
    }

    private static InetAddress loopbackIpv4() {
        try {
            return InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        } catch (UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer avviaServizio() {
        try {
            // Bind e URL sullo stesso indirizzo IPv4 esplicito, anche con java.net.preferIPv6Addresses=true.
            HttpServer server = HttpServer.create(new InetSocketAddress(LOOPBACK_IPV4, 0), 0);
            // Più thread: una risposta lenta non deve bloccare le chiamate dei test successivi.
            server.setExecutor(ESECUTORE);
            server.createContext("/analyze", RizzoPiiDiProva::rispondi);
            server.createContext("/health", scambio -> {
                scambio.sendResponseHeaders(STATO_SALUTE.get(), -1);
                scambio.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void rispondi(HttpExchange scambio) throws IOException {
        RICEVUTI.add(new String(scambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        byte[] corpo = CORPO.get().getBytes(StandardCharsets.UTF_8);
        scambio.getResponseHeaders().add("Content-Type", "application/json");
        Comportamento comportamento = COMPORTAMENTO.get();
        if (comportamento == Comportamento.INTERROTTO) {
            // Metà risposta, poi un errore: il server HTTP del JDK chiude la connessione e il corpo resta incompleto.
            scambio.sendResponseHeaders(200, corpo.length + 1_000L);
            scambio.getResponseBody().write(corpo, 0, Math.min(5, corpo.length));
            scambio.getResponseBody().flush();
            throw new IOException("connessione interrotta dal servizio simulato");
        }
        try (scambio) {
            if (comportamento == Comportamento.LENTO) {
                Thread.sleep(RITARDO.get().toMillis());
            }
            scambio.sendResponseHeaders(STATO.get(), corpo.length);
            scambio.getResponseBody().write(corpo);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            // Atteso con LENTO: il client ha già rinunciato e chiuso la connessione.
        }
    }
}
