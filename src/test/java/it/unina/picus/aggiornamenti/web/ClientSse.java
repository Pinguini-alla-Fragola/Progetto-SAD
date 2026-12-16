package it.unina.picus.aggiornamenti.web;

import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Un utente con la propria sessione su Tomcat reale: accede con il login JSON, invia comandi con il token CSRF e
 * apre il flusso {@code /api/eventi}, letto riga per riga come farebbe {@code EventSource}.
 */
final class ClientSse {

    private static final Pattern CAMPO = Pattern.compile("\"(headerName|token)\"\\s*:\\s*\"([^\"]+)\"");
    private static final Duration ATTESA = Duration.ofSeconds(5);

    private final String base;
    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .cookieHandler(new CookieManager()).build();
    private String intestazioneCsrf;
    private String tokenCsrf;

    ClientSse(int porta) {
        this.base = "http://localhost:" + porta;
    }

    ClientSse accedi(String email, String password) throws IOException, InterruptedException {
        leggiCsrf();
        var risposta = post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
        if (risposta.statusCode() != 204) {
            throw new AssertionError("Accesso non riuscito: " + risposta.statusCode());
        }
        leggiCsrf();
        return this;
    }

    HttpResponse<String> get(String percorso) throws IOException, InterruptedException {
        var richiesta = HttpRequest.newBuilder(URI.create(base + percorso))
                .header("Accept", "application/json").GET().build();
        return client.send(richiesta, HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> post(String percorso, String json) throws IOException, InterruptedException {
        var richiesta = HttpRequest.newBuilder(URI.create(base + percorso)).header(intestazioneCsrf, tokenCsrf)
                .header("Content-Type", "application/json")
                .POST(json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json))
                .build();
        return client.send(richiesta, HttpResponse.BodyHandlers.ofString());
    }

    /** Apre il flusso e restituisce la risposta appena arrivano le intestazioni. */
    Flusso apriFlusso() throws IOException, InterruptedException {
        return apriFlusso(null);
    }

    /**
     * Apre il flusso come la riconnessione automatica di {@code EventSource}, che rimanda l'id dell'ultimo evento.
     *
     * @param ultimoEvento valore di {@code Last-Event-ID}; {@code null} per non inviarlo
     */
    Flusso apriFlusso(String ultimoEvento) throws IOException, InterruptedException {
        var richiesta = HttpRequest.newBuilder(URI.create(base + EventiController.PERCORSO))
                .header("Accept", "text/event-stream").header("Accept-Encoding", "gzip");
        if (ultimoEvento != null) {
            richiesta.header("Last-Event-ID", ultimoEvento);
        }
        HttpResponse<Stream<String>> risposta = client.send(richiesta.GET().build(),
                HttpResponse.BodyHandlers.ofLines());
        return new Flusso(risposta);
    }

    private void leggiCsrf() throws IOException, InterruptedException {
        var risposta = get("/api/auth/csrf");
        Matcher campo = CAMPO.matcher(risposta.body());
        while (campo.find()) {
            if ("headerName".equals(campo.group(1))) {
                intestazioneCsrf = campo.group(2);
            } else {
                tokenCsrf = campo.group(2);
            }
        }
    }

    /**
     * Evento letto dal flusso.
     *
     * @param nome campo {@code event}
     * @param dati campo {@code data}
     * @param riconnessione campo {@code retry}, se presente
     * @param id campo {@code id}, se presente
     */
    record Evento(String nome, String dati, String riconnessione, String id) {}

    /** Un flusso aperto: le righe arrivano in coda da un thread di lettura; la fine del flusso è un evento nullo. */
    static final class Flusso implements AutoCloseable {

        private static final Evento FINE = new Evento(null, null, null, null);

        private final HttpResponse<Stream<String>> risposta;
        private final BlockingQueue<Evento> eventi = new LinkedBlockingQueue<>();
        private final Thread lettore;

        private Flusso(HttpResponse<Stream<String>> risposta) {
            this.risposta = risposta;
            this.lettore = Thread.ofVirtual().start(this::leggi);
        }

        int stato() {
            return risposta.statusCode();
        }

        java.util.Optional<String> intestazione(String nome) {
            return risposta.headers().firstValue(nome);
        }

        /** Il prossimo evento entro qualche secondo; {@code null} se il server ha chiuso il flusso. */
        Evento prossimo() throws InterruptedException {
            Evento evento = eventi.poll(ATTESA.toMillis(), TimeUnit.MILLISECONDS);
            if (evento == null) {
                throw new AssertionError("Nessun evento entro " + ATTESA);
            }
            return evento == FINE ? null : evento;
        }

        /** I battiti intermedi non devono prolungare l'attesa se il segnale non arriva mai. */
        Evento prossimo(String nome) throws InterruptedException {
            long fine = System.nanoTime() + ATTESA.toNanos();
            long resto;
            while ((resto = fine - System.nanoTime()) > 0) {
                Evento evento = eventi.poll(resto, TimeUnit.NANOSECONDS);
                if (evento == null) break;
                if (evento == FINE) return null;
                if (nome.equals(evento.nome())) return evento;
            }
            throw new AssertionError("Nessun evento " + nome + " entro " + ATTESA);
        }

        /** Nomi degli eventi arrivati entro l'attesa indicata. */
        java.util.List<String> nomiEntro(Duration attesa) throws InterruptedException {
            java.util.List<String> nomi = new java.util.ArrayList<>();
            long fine = System.nanoTime() + attesa.toNanos();
            long resto;
            while ((resto = fine - System.nanoTime()) > 0) {
                Evento evento = eventi.poll(resto, TimeUnit.NANOSECONDS);
                if (evento != null) {
                    nomi.add(evento == FINE ? "(fine)" : evento.nome());
                }
            }
            return nomi;
        }

        /**
         * Nomi degli eventi già arrivati e di quelli che seguono, fino al primo battito accodato dopo questa
         * chiamata compreso, o fino alla fine del flusso ({@code (fine)}). Il battito parte a intervalli fissi, quindi
         * l'attesa finisce al battito successivo invece che a una scadenza scelta dal test.
         */
        java.util.List<String> nomiFinoAlBattito() throws InterruptedException {
            java.util.List<String> nomi = new java.util.ArrayList<>();
            for (Evento evento = eventi.poll(); evento != null; evento = eventi.poll()) {
                nomi.add(evento == FINE ? "(fine)" : evento.nome());
            }
            if (nomi.contains("(fine)")) {
                return nomi;
            }
            Evento evento;
            do {
                evento = prossimo();
                nomi.add(evento == null ? "(fine)" : evento.nome());
            } while (evento != null && !"battito".equals(evento.nome()));
            return nomi;
        }

        /** Vero se il server chiude il flusso entro qualche secondo, dopo eventuali altri eventi. */
        boolean chiusoDalServer() throws InterruptedException {
            long fine = System.nanoTime() + ATTESA.toNanos();
            long resto;
            while ((resto = fine - System.nanoTime()) > 0) {
                if (eventi.poll(resto, TimeUnit.NANOSECONDS) == FINE) {
                    return true;
                }
            }
            return false;
        }

        private void leggi() {
            Map<String, String> campi = new HashMap<>();
            try (Stream<String> righe = risposta.body()) {
                righe.forEach(riga -> {
                    if (riga.isEmpty()) {
                        if (!campi.isEmpty()) {
                            eventi.add(new Evento(campi.get("event"), campi.get("data"), campi.get("retry"),
                                    campi.get("id")));
                        }
                        campi.clear();
                    } else if (!riga.startsWith(":")) {
                        int duePunti = riga.indexOf(':');
                        campi.put(riga.substring(0, duePunti), riga.substring(duePunti + 1).strip());
                    }
                });
            } catch (RuntimeException interrotto) {
                // chiusura dal client o connessione caduta: è comunque la fine del flusso
            }
            eventi.add(FINE);
        }

        @Override
        public void close() {
            lettore.interrupt();
            risposta.body().close();
        }
    }
}
