package it.unina.picus.utenze.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Reverse proxy di un solo host, con la regola di {@code docs/altro/pagina-stato-servizi.md}: {@code /stato} e
 * {@code /stato/...} vanno al servizio di stato, tutto il resto a PICUS. Serve a seguire su HTTP vero il link
 * predefinito {@code /stato/} della pagina di accesso, che senza proxy resterebbe su PICUS. Solo GET, senza cookie.
 */
final class ProxyDiProva implements AutoCloseable {
    private static final Duration ATTESA = Duration.ofSeconds(10);
    private static final Set<String> INTESTAZIONI_ESCLUSE =
        Set.of("connection", "content-length", "date", "keep-alive", "transfer-encoding");

    /** Una richiesta inoltrata: il percorso e l'applicazione che l'ha ricevuta. */
    record Inoltro(String percorso, String destinazione) {
    }

    private final HttpServer server;
    private final ExecutorService esecutore = Executors.newCachedThreadPool();
    private final HttpClient client = HttpClient.newBuilder()
        .proxy(HttpClient.Builder.NO_PROXY)
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(ATTESA)
        .build();
    private final List<Inoltro> inoltri = new CopyOnWriteArrayList<>();
    private final URI servizioStato;
    private volatile URI picus;

    private ProxyDiProva(URI servizioStato) throws IOException {
        this.servizioStato = servizioStato;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::inoltra);
        server.setExecutor(esecutore);
        server.start();
    }

    static ProxyDiProva davantiA(URI servizioStato) {
        try {
            return new ProxyDiProva(servizioStato);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** L'indirizzo di PICUS si conosce solo dopo l'avvio del suo Tomcat. */
    void picusA(URI indirizzo) {
        picus = indirizzo;
    }

    /** Indirizzo pubblico del sito, come lo vede il browser. */
    URI base() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    List<Inoltro> inoltri() {
        return List.copyOf(inoltri);
    }

    void dimenticaInoltri() {
        inoltri.clear();
    }

    @Override
    public void close() {
        server.stop(0);
        esecutore.shutdownNow();
    }

    private void inoltra(HttpExchange scambio) throws IOException {
        try (scambio) {
            String percorso = scambio.getRequestURI().getPath();
            boolean allaPaginaDiStato = "/stato".equals(percorso) || percorso.startsWith("/stato/");
            URI destinazione = allaPaginaDiStato ? servizioStato : picus;
            inoltri.add(new Inoltro(percorso, allaPaginaDiStato ? "servizio-stato" : "picus"));
            if (!"GET".equals(scambio.getRequestMethod()) || destinazione == null) {
                scambio.sendResponseHeaders(destinazione == null ? 502 : 405, -1);
                return;
            }
            HttpRequest.Builder richiesta = HttpRequest.newBuilder(destinazione.resolve(scambio.getRequestURI().getRawPath()
                    + (scambio.getRequestURI().getRawQuery() == null ? "" : "?" + scambio.getRequestURI().getRawQuery())))
                .timeout(ATTESA)
                .GET();
            for (String nome : List.of("Accept", "Accept-Language")) {
                String valore = scambio.getRequestHeaders().getFirst(nome);
                if (valore != null) {
                    richiesta.header(nome, valore);
                }
            }
            HttpResponse<byte[]> risposta = client.send(richiesta.build(), HttpResponse.BodyHandlers.ofByteArray());
            risposta.headers().map().forEach((nome, valori) -> {
                if (!nome.startsWith(":") && !INTESTAZIONI_ESCLUSE.contains(nome.toLowerCase(Locale.ROOT))) {
                    scambio.getResponseHeaders().put(nome, valori);
                }
            });
            byte[] corpo = risposta.body();
            scambio.sendResponseHeaders(risposta.statusCode(), corpo.length == 0 ? -1 : corpo.length);
            if (corpo.length > 0) {
                scambio.getResponseBody().write(corpo);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Inoltro interrotto", e);
        }
    }
}
