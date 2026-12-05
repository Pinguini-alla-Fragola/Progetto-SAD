package it.unina.picus.stato.pubblicazione;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.springframework.stereotype.Component;

import it.unina.picus.stato.pubblicazione.StatoPubblico.StatoServizio;

/** Controlla l'endpoint configurato dalla rete del monitor. La sonda SMTP legge soltanto il saluto del server. */
@Component
class SondaDisponibilita {
    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private static final Duration SOGLIA_LENTA = Duration.ofSeconds(2);
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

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
            socket.setSoTimeout(timeoutMs);
            String saluto = new String(socket.getInputStream().readNBytes(4), StandardCharsets.US_ASCII);
            return ("220 ".equals(saluto) || "220-".equals(saluto))
                    ? StatoServizio.OPERATIVO : StatoServizio.NON_DISPONIBILE;
        }
    }
}
