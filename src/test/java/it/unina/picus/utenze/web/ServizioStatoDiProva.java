package it.unina.picus.utenze.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.web.util.HtmlUtils;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Servizio di stato su un indirizzo proprio ({@code 127.0.0.1}, porta libera), distinto da PICUS, per seguire su HTTP
 * vero il link «Stato dei servizi» della pagina di accesso. Serve i file veri del modulo {@code servizio-stato} (la pagina
 * di {@code pagina-stato/} e stile, script e carattere di {@code static/stato/}) e ne riproduce i due comportamenti
 * che contano per il percorso dal login: {@code /stato} risponde 308 verso {@code stato/} e il link «Accedi a PICUS»
 * della pagina punta all'indirizzo configurato, come {@code STATO_URL_ACCESSO}. Il comportamento del servizio vero è
 * verificato dai test del modulo {@code servizio-stato}.
 */
final class ServizioStatoDiProva implements AutoCloseable {
    private static final Path RISORSE = Path.of("servizio-stato", "src", "main", "resources");
    private static final Path PAGINA = RISORSE.resolve(Path.of("pagina-stato", "index.html"));
    private static final Path STATICI = RISORSE.resolve(Path.of("static", "stato"));
    private static final Map<String, String> ACCESSI = Map.of(
        "data-accesso=\"/login\"", "data-accesso=\"%s\"",
        "href=\"/login\" data-link-accesso", "href=\"%s\" data-link-accesso");
    private static final String DATI = """
        {"riepilogo":"OPERATIVO","ultimaRilevazione":null,"validoFinoA":null,\
        "componenti":[{"id":"picus","nome":"PICUS","stato":"SCONOSCIUTO"}],"incidenti":[],"manutenzioni":[]}""";

    private final HttpServer server;
    private final ExecutorService esecutore = Executors.newCachedThreadPool();
    private final List<String> richieste = new CopyOnWriteArrayList<>();
    private volatile String accesso = "/login";

    private ServizioStatoDiProva() throws IOException {
        if (!Files.isRegularFile(PAGINA) || !Files.isDirectory(STATICI)) {
            throw new IllegalStateException("File del servizio di stato non trovati sotto " + RISORSE.toAbsolutePath()
                + ": i test si eseguono dalla radice del repository");
        }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::rispondi);
        server.setExecutor(esecutore);
        server.start();
    }

    static ServizioStatoDiProva avvia() {
        try {
            return new ServizioStatoDiProva();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Indirizzo di base del servizio, senza percorso. */
    URI base() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    /** Indirizzo pubblico della pagina, come lo si configura in {@code PICUS_STATO_URL}. */
    URI pagina() {
        return base().resolve("/stato/");
    }

    /** Dove porta il link «Accedi a PICUS» della pagina, come {@code STATO_URL_ACCESSO}. */
    void accessoA(String indirizzo) {
        accesso = indirizzo;
    }

    /** Percorsi richiesti a questo servizio, in ordine. */
    List<String> richieste() {
        return List.copyOf(richieste);
    }

    void dimenticaRichieste() {
        richieste.clear();
    }

    @Override
    public void close() {
        server.stop(0);
        esecutore.shutdownNow();
    }

    private void rispondi(HttpExchange scambio) throws IOException {
        try (scambio) {
            String percorso = scambio.getRequestURI().getPath();
            richieste.add(percorso);
            if (!"GET".equals(scambio.getRequestMethod())) {
                invia(scambio, 405, "text/plain", new byte[0]);
            } else if ("/stato".equals(percorso)) {
                scambio.getResponseHeaders().add("Location", "stato/");
                invia(scambio, 308, "text/plain", new byte[0]);
            } else if ("/stato/".equals(percorso) || "/stato/index.html".equals(percorso)) {
                invia(scambio, 200, "text/html;charset=UTF-8", html().getBytes(StandardCharsets.UTF_8));
            } else if ("/stato/stato.json".equals(percorso)) {
                invia(scambio, 200, "application/json", DATI.getBytes(StandardCharsets.UTF_8));
            } else if (percorso.startsWith("/stato/")) {
                file(scambio, percorso.substring("/stato/".length()));
            } else {
                invia(scambio, 404, "text/plain", new byte[0]);
            }
        }
    }

    private String html() throws IOException {
        String html = Files.readString(PAGINA, StandardCharsets.UTF_8);
        String valore = HtmlUtils.htmlEscape(accesso);
        for (Map.Entry<String, String> sostituzione : ACCESSI.entrySet()) {
            if (!html.contains(sostituzione.getKey())) {
                throw new IllegalStateException("La pagina di stato non ha più " + sostituzione.getKey()
                    + ": aggiornare ServizioStatoDiProva insieme a PaginaStato");
            }
            html = html.replace(sostituzione.getKey(), sostituzione.getValue().formatted(valore));
        }
        return html;
    }

    private static void file(HttpExchange scambio, String relativo) throws IOException {
        Path file = STATICI.resolve(relativo).normalize();
        if (!file.startsWith(STATICI) || !Files.isRegularFile(file)) {
            invia(scambio, 404, "text/plain", new byte[0]);
            return;
        }
        invia(scambio, 200, tipo(file.getFileName().toString()), Files.readAllBytes(file));
    }

    private static String tipo(String nome) {
        if (nome.endsWith(".css")) {
            return "text/css";
        }
        if (nome.endsWith(".js")) {
            return "text/javascript";
        }
        if (nome.endsWith(".woff2")) {
            return "font/woff2";
        }
        if (nome.endsWith(".svg")) {
            return "image/svg+xml";
        }
        return "text/plain";
    }

    private static void invia(HttpExchange scambio, int codice, String tipo, byte[] corpo) throws IOException {
        scambio.getResponseHeaders().add("Content-Type", tipo);
        scambio.sendResponseHeaders(codice, corpo.length == 0 ? -1 : corpo.length);
        if (corpo.length > 0) {
            scambio.getResponseBody().write(corpo);
        }
    }
}
