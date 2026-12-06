package it.unina.picus.stato;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

/**
 * Fixture sintetica: un PICUS finto che espone soltanto {@code /actuator/health}, da avviare e fermare durante una
 * prova per simulare l'applicazione principale accesa o spenta. Non usa la rete esterna né dati reali: ascolta su
 * una porta libera di {@code 127.0.0.1} e risponde {@code {"status":"UP"}}.
 */
final class PicusDiProva implements AutoCloseable {
    private static final byte[] SALUTE = "{\"status\":\"UP\"}".getBytes(StandardCharsets.UTF_8);

    private final HttpServer server;
    private final AtomicInteger richieste = new AtomicInteger();
    private volatile boolean acceso;

    private PicusDiProva(HttpServer server) {
        this.server = server;
    }

    /** Avvia il PICUS finto su una porta libera. */
    static PicusDiProva avvia() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            PicusDiProva picus = new PicusDiProva(server);
            server.createContext("/actuator/health", scambio -> {
                picus.richieste.incrementAndGet();
                scambio.getResponseHeaders().add("Content-Type", "application/json");
                scambio.sendResponseHeaders(200, SALUTE.length);
                try (var corpo = scambio.getResponseBody()) {
                    corpo.write(SALUTE);
                }
            });
            server.start();
            picus.acceso = true;
            return picus;
        } catch (IOException e) {
            throw new UncheckedIOException("PICUS di prova non avviato", e);
        }
    }

    /** Indirizzo di health da mettere nella configurazione del servizio di stato. */
    URI indirizzoSalute() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/actuator/health");
    }

    /** Ferma il PICUS finto: da qui la sua porta rifiuta le connessioni. */
    void ferma() {
        if (acceso) {
            server.stop(0);
            acceso = false;
        }
    }

    boolean acceso() {
        return acceso;
    }

    /** Richieste ricevute su {@code /actuator/health} dall'avvio. */
    int richiesteRicevute() {
        return richieste.get();
    }

    @Override
    public void close() {
        ferma();
    }

    /**
     * Indirizzo di health su una porta di {@code 127.0.0.1} dove non ascolta nessuno: un servizio mai avviato.
     * La porta è stata appena liberata, quindi le connessioni sono rifiutate subito invece di attendere un timeout.
     */
    static URI indirizzoSenzaServizio() {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return URI.create("http://127.0.0.1:" + socket.getLocalPort() + "/actuator/health");
        } catch (IOException e) {
            throw new UncheckedIOException("Nessuna porta libera", e);
        }
    }
}
