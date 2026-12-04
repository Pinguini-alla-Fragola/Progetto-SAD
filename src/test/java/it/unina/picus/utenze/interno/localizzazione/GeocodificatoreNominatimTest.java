package it.unina.picus.utenze.interno.localizzazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore.Coordinate;
import tools.jackson.databind.json.JsonMapper;

@DisplayName("Lettura delle risposte di Nominatim")
class GeocodificatoreNominatimTest {

    private final GeocodificatoreNominatim geocodificatore = new GeocodificatoreNominatim(
            HttpClient.newHttpClient(), JsonMapper.builder().build(), URI.create("http://localhost:1/search"), "prova");

    @Test
    @DisplayName("Il primo risultato in Campania diventa il punto della sede")
    void primoRisultato() {
        assertThat(geocodificatore.primoRisultato("""
                [{"lat":"40.8412980","lon":"14.2487780","display_name":"156, Via Toledo, Napoli"}]
                """)).contains(new Coordinate(40.841298, 14.248778));
    }

    @Test
    @DisplayName("Nessun risultato, o un omonimo fuori dalla Campania, significa indirizzo non trovato")
    void nessunRisultato() {
        assertThat(geocodificatore.primoRisultato("[]")).isEmpty();
        assertThat(geocodificatore.primoRisultato("[{\"lat\":\"45.46\",\"lon\":\"9.19\"}]")).isEmpty();
    }

    @Test
    @DisplayName("Una risposta illeggibile vale come servizio non disponibile")
    void rispostaIlleggibile() {
        assertThatThrownBy(() -> geocodificatore.primoRisultato("<html>")).isInstanceOf(LocalizzazioneNonDisponibileException.class);
        assertThatThrownBy(() -> geocodificatore.primoRisultato("[{\"lat\":\"nord\",\"lon\":\"14\"}]"))
                .isInstanceOf(LocalizzazioneNonDisponibileException.class);
    }

    @Test
    @DisplayName("Un servizio irraggiungibile produce l'errore di localizzazione, non un errore generico")
    void servizioIrraggiungibile() {
        assertThatThrownBy(() -> geocodificatore.cerca("Via Toledo 156", "Napoli", "Napoli"))
                .isInstanceOf(LocalizzazioneNonDisponibileException.class);
    }

    @Test
    @DisplayName("Interroga il servizio una volta al secondo e tratta una risposta non riuscita come indisponibile")
    void interrogaIlServizioRispettandoLIntervallo() throws IOException {
        List<String> query = new ArrayList<>();
        AtomicInteger chiamate = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/search", scambio -> {
            query.add(scambio.getRequestURI().getRawQuery());
            boolean prima = chiamate.getAndIncrement() == 0;
            byte[] corpo = (prima ? "[{\"lat\":\"40.84\",\"lon\":\"14.25\"}]" : "occupato")
                    .getBytes(StandardCharsets.UTF_8);
            scambio.sendResponseHeaders(prima ? 200 : 503, corpo.length);
            scambio.getResponseBody().write(corpo);
            scambio.close();
        });
        server.start();
        try {
            var locale = new GeocodificatoreNominatim(HttpClient.newHttpClient(), JsonMapper.builder().build(),
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/search"), "prova");
            long inizio = System.nanoTime();
            assertThat(locale.cerca("Via Toledo 156", "Napoli", " ")).contains(new Coordinate(40.84, 14.25));
            assertThatThrownBy(() -> locale.cerca("Via Toledo 156", "Napoli", "Napoli"))
                    .isInstanceOf(LocalizzazioneNonDisponibileException.class);
            assertThat(System.nanoTime() - inizio).isGreaterThanOrEqualTo(1_000_000_000L);
            assertThat(query.get(0)).doesNotContain("county=");
            assertThat(query.get(1)).contains("county=Napoli");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Con molte ricerche insieme ne attendono il turno solo poche: le altre sono rifiutate subito")
    void codaDelleRicercheLimitata() throws Exception {
        AtomicInteger chiamate = new AtomicInteger();
        HttpServer server = servizio(query -> {
            chiamate.incrementAndGet();
            return "[{\"lat\":\"40.84\",\"lon\":\"14.25\"}]";
        });
        // Turni ogni 200 ms e attesa massima di 900 ms: trovano posto 5 ricerche (0, 200, 400, 600 e 800 ms).
        var locale = new GeocodificatoreNominatim(HttpClient.newHttpClient(), JsonMapper.builder().build(),
                indirizzo(server), "prova", Duration.ofMillis(200), Duration.ofMillis(900));
        ExecutorService esecutore = Executors.newFixedThreadPool(20);
        try {
            var via = new CountDownLatch(1);
            List<Future<Boolean>> esiti = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                String strada = "Via Toledo " + (i + 1);
                esiti.add(esecutore.submit(() -> {
                    via.await();
                    try {
                        return locale.cerca(strada, "Napoli", "Napoli").isPresent();
                    } catch (LocalizzazioneNonDisponibileException e) {
                        return false;
                    }
                }));
            }
            via.countDown();
            int riuscite = 0;
            for (Future<Boolean> esito : esiti) {
                riuscite += esito.get() ? 1 : 0;
            }

            assertThat(chiamate.get()).as("chiamate al servizio esterno").isEqualTo(5);
            assertThat(riuscite).isEqualTo(5);
        } finally {
            esecutore.shutdownNow();
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Un indirizzo già trovato non interroga di nuovo il servizio; uno non trovato sì")
    void indirizziTrovatiInCache() throws Exception {
        AtomicInteger chiamate = new AtomicInteger();
        HttpServer server = servizio(query -> {
            chiamate.incrementAndGet();
            return query.contains("Inesistente") ? "[]" : "[{\"lat\":\"40.84\",\"lon\":\"14.25\"}]";
        });
        var locale = new GeocodificatoreNominatim(HttpClient.newHttpClient(), JsonMapper.builder().build(),
                indirizzo(server), "prova", Duration.ofMillis(10), Duration.ofSeconds(1));
        try {
            assertThat(locale.cerca("Via Toledo 156", "Napoli", "Napoli")).contains(new Coordinate(40.84, 14.25));
            assertThat(locale.cerca("via  TOLEDO 156 ", "Napoli", "Napoli")).contains(new Coordinate(40.84, 14.25));
            assertThat(chiamate.get()).as("stesso indirizzo, scritto in modo diverso").isEqualTo(1);

            assertThat(locale.cerca("Via Toledo 156", "Pozzuoli", "Napoli")).isPresent();
            assertThat(chiamate.get()).as("stessa via in un altro comune").isEqualTo(2);

            assertThat(locale.cerca("Via Inesistente 3", "Napoli", "Napoli")).isEmpty();
            assertThat(locale.cerca("Via Inesistente 3", "Napoli", "Napoli")).isEmpty();
            assertThat(chiamate.get()).as("un indirizzo non trovato si cerca di nuovo").isEqualTo(4);
        } finally {
            server.stop(0);
        }
    }

    /** Servizio locale che risponde 200 con il corpo calcolato dalla query decodificata. */
    private static HttpServer servizio(Function<String, String> risposta) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/search", scambio -> {
            byte[] corpo = risposta.apply(scambio.getRequestURI().getQuery()).getBytes(StandardCharsets.UTF_8);
            scambio.sendResponseHeaders(200, corpo.length);
            scambio.getResponseBody().write(corpo);
            scambio.close();
        });
        server.start();
        return server;
    }

    private static URI indirizzo(HttpServer server) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/search");
    }
}