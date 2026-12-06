package it.unina.picus.stato.interno.applicazione;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Component;

import it.unina.picus.stato.api.StatoPubblico.StatoServizio;

/** Controlla l'endpoint dalla rete del monitor. Una sessione SMTP si conclude con QUIT, senza inviare posta. */
@Component
class SondaDisponibilita {
    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private static final Duration SOGLIA_LENTA = Duration.ofSeconds(2);
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT)
            .version(HttpClient.Version.HTTP_1_1).build();

    /** Interpreta un errore di trasporto come indisponibilità e una risposta positiva lenta come degradazione. */
    StatoServizio misura(URI indirizzo) throws InterruptedException {
        long inizio = System.nanoTime();
        try {
            StatoServizio esito = "smtp".equalsIgnoreCase(indirizzo.getScheme()) ? smtp(indirizzo) : http(indirizzo);
            if (esito == StatoServizio.OPERATIVO && System.nanoTime() - inizio >= SOGLIA_LENTA.toNanos()) {
                return StatoServizio.DEGRADATO;
            }
            return esito;
        } catch (IOException e) {
            return StatoServizio.NON_DISPONIBILE;
        }
    }

    private StatoServizio http(URI indirizzo) throws IOException, InterruptedException {
        var richiesta = HttpRequest.newBuilder(indirizzo).timeout(TIMEOUT).GET().build();
        var risposta = client.send(richiesta, HttpResponse.BodyHandlers.ofInputStream());
        // Bastano le intestazioni: chiudere lo stream evita di attendere anche un corpo lento o senza fine.
        try (var corpo = risposta.body()) {
            int codice = risposta.statusCode();
            if (codice == 429) return StatoServizio.DEGRADATO;
            return codice >= 200 && codice < 300 ? StatoServizio.OPERATIVO : StatoServizio.NON_DISPONIBILE;
        }
    }

    private StatoServizio smtp(URI indirizzo) throws IOException {
        int timeoutMs = Math.toIntExact(TIMEOUT.toMillis());
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress(indirizzo.getHost(), indirizzo.getPort()), timeoutMs);
            long scadenza = System.nanoTime() + TIMEOUT.toNanos();
            var ingresso = new BufferedInputStream(socket.getInputStream());
            if (!rispostaSmtp(socket, ingresso, "220", scadenza)) return StatoServizio.NON_DISPONIBILE;
            socket.getOutputStream().write("QUIT\r\n".getBytes(StandardCharsets.US_ASCII));
            return rispostaSmtp(socket, ingresso, "221", scadenza) ? StatoServizio.OPERATIVO : StatoServizio.NON_DISPONIBILE;
        }
    }

    /** Consuma anche le continuazioni dello stesso codice entro la scadenza dell'intero scambio. */
    private static boolean rispostaSmtp(Socket socket, InputStream ingresso, String codice, long scadenza)
            throws IOException {
        String riga;
        do {
            riga = rigaSmtp(socket, ingresso, scadenza);
        } while (riga.startsWith(codice + "-"));
        return riga.equals(codice) || riga.startsWith(codice + " ");
    }

    /** Legge una riga SMTP di massimo 512 ottetti incluso il terminatore CRLF. */
    private static String rigaSmtp(Socket socket, InputStream ingresso, long scadenza) throws IOException {
        var testo = new StringBuilder();
        for (int i = 0; i < 512; i++) {
            long residuo = scadenza - System.nanoTime();
            if (residuo <= 0) throw new SocketTimeoutException("Risposta SMTP scaduta");
            socket.setSoTimeout((int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(residuo)));
            int carattere = ingresso.read();
            if (carattere == -1) break;
            if (carattere == '\n' && !testo.isEmpty() && testo.charAt(testo.length() - 1) == '\r') {
                return testo.substring(0, testo.length() - 1);
            }
            testo.append((char) carattere);
        }
        throw new IOException("Riga SMTP incompleta o troppo lunga");
    }
}
