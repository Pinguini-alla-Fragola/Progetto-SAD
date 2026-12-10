package it.unina.picus.utenze.interno.localizzazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore.Coordinate;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore.IndirizzoTrovato;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore.Riquadro;
import tools.jackson.databind.json.JsonMapper;

@DisplayName("Suggerimenti degli indirizzi con Photon")
class GeocodificatorePhotonTest {

    private final GeocodificatorePhoton geocodificatore = new GeocodificatorePhoton(
            HttpClient.newHttpClient(), JsonMapper.builder().build(), URI.create("http://localhost:1/api"), "prova");

    @Test
    @DisplayName("Tiene civici e vie del comune, in Campania, senza doppioni: un civico arriva con CAP e quartiere")
    void leggeCiviciEVie() {
        String risposta = "{\"type\":\"FeatureCollection\",\"features\":[" + String.join(",",
                civico("Via Toledo", "156", "Napoli", "80134", "Montecalvario", 14.2488, 40.8413),
                civico("Via Toledo", "156", "Napoli", "80134", "Montecalvario", 14.2489, 40.8414),
                via("Via Toledo", "Napoli", 14.2484, 40.8434),
                civico("Via Toledo", "3", "Pozzuoli", "80078", null, 14.11, 40.82),
                civico("Via Toledo", "9", "Napoli", "80134", null, 9.19, 45.46),
                "{\"geometry\":{\"coordinates\":[14.25,40.84]},\"properties\":{\"type\":\"house\",\"city\":\"Napoli\","
                        + "\"street\":\"Via Toledo\",\"countrycode\":\"FR\",\"housenumber\":\"7\"}}") + "]}";

        assertThat(geocodificatore.leggi(risposta, "via toledo", "Napoli")).containsExactly(
                new IndirizzoTrovato("Via Toledo", "156", "80134", "Montecalvario", new Coordinate(40.8413, 14.2488)),
                new IndirizzoTrovato("Via Toledo", null, null, null, new Coordinate(40.8434, 14.2484)));
    }

    @Test
    @DisplayName("Se la mappa conosce solo la via, il civico scritto completa il suggerimento nel punto della via")
    void civicoScrittoSuUnaVia() {
        String risposta = "{\"features\":[" + via("Via dell'Epomeo", "Napoli", 14.18, 40.85) + "]}";

        assertThat(geocodificatore.leggi(risposta, "via dell'epomeo, 45/B", "napoli"))
                .extracting(IndirizzoTrovato::indirizzo).containsExactly("Via dell'Epomeo 45/B");
    }

    @Test
    @DisplayName("Se la via con il civico scritto e il civico della mappa coincidono, resta il civico, in qualsiasi ordine")
    void civicoDellaMappaPrimaDellaVia() {
        String strada = via("Via Toledo", "Napoli", 14.2484, 40.8434);
        String numero = civico("Via Toledo", "156", "Napoli", "80134", "Montecalvario", 14.2488, 40.8413);
        var atteso = new IndirizzoTrovato("Via Toledo", "156", "80134", "Montecalvario", new Coordinate(40.8413, 14.2488));

        assertThat(geocodificatore.leggi("{\"features\":[" + strada + "," + numero + "]}", "via toledo 156", "Napoli"))
                .containsExactly(atteso);
        assertThat(geocodificatore.leggi("{\"features\":[" + numero + "," + strada + "]}", "via toledo 156", "Napoli"))
                .containsExactly(atteso);
    }

    @Test
    @DisplayName("Il civico della mappa vince anche se arriva dopo i primi sei risultati, e tiene il posto della via")
    void civicoDellaMappaOltreIlLimite() {
        List<String> risultati = new ArrayList<>(List.of(via("Via Toledo", "Napoli", 14.2484, 40.8434)));
        for (int i = 1; i <= 6; i++) {
            risultati.add(civico("Via Toledo", "156" + (char) ('a' + i - 1), "Napoli", null, null, 14.25, 40.84));
        }
        risultati.add(civico("Via Toledo", "156", "Napoli", "80134", null, 14.2488, 40.8413));

        List<IndirizzoTrovato> trovati = geocodificatore.leggi(
                "{\"features\":[" + String.join(",", risultati) + "]}", "via toledo 156", "Napoli");

        assertThat(trovati).hasSize(GeocodificatorePhoton.MAX_SUGGERIMENTI);
        assertThat(trovati.getFirst()).isEqualTo(
                new IndirizzoTrovato("Via Toledo", "156", "80134", null, new Coordinate(40.8413, 14.2488)));
    }

    @Test
    @DisplayName("Il comune si confronta senza badare a maiuscole, accenti e apostrofi")
    void comuneConfrontabile() {
        String risposta = "{\"features\":[" + civico("Via Roma", "1", "Sant’Anastasia", null, null, 14.40, 40.87) + "]}";

        assertThat(geocodificatore.leggi(risposta, "via roma 1", "Sant'Anastasia")).hasSize(1);
        assertThat(geocodificatore.leggi(risposta, "via roma 1", "Santa Maria Capua Vetere")).isEmpty();
    }

    @Test
    @DisplayName("Al massimo sei suggerimenti")
    void alMassimoSei() {
        List<String> risultati = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            risultati.add(civico("Via Toledo", Integer.toString(i), "Napoli", null, null, 14.25, 40.84));
        }

        assertThat(geocodificatore.leggi("{\"features\":[" + String.join(",", risultati) + "]}", "via toledo", "Napoli"))
                .hasSize(GeocodificatorePhoton.MAX_SUGGERIMENTI);
    }

    @ParameterizedTest(name = "\"{0}\" finisce con il civico \"{1}\"")
    @CsvSource(delimiter = '|', nullValues = "-", value = {
            "Via Toledo 156|156", "Via Toledo, 12b|12b", "Via Toledo 12/A|12/A", "Via Toledo 12 bis|12 bis",
            "Via Toledo 12BIS|12BIS", "Via Toledo 3 12b|12b", "Via A/B 12|12", "Via Toledo 12/|-",
            "Via Toledo 12  bis|-", "Via Toledo|-", "Via IV Novembre|-", "156|-"})
    void civicoFinale(String testo, String civico) {
        assertThat(GeocodificatorePhoton.civicoFinale(testo)).isEqualTo(civico);
    }

    @Test
    @DisplayName("Un testo lungo, con molti spazi o molte cifre, si esamina in tempo lineare")
    void civicoFinaleSenzaRitorniIndietro() {
        String spazi = "Via" + "\t".repeat(100_000) + "x";
        String cifre = "Via " + "1".repeat(100_000) + "x!";

        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            assertThat(GeocodificatorePhoton.civicoFinale(spazi)).isNull();
            assertThat(GeocodificatorePhoton.civicoFinale(cifre)).isNull();
        });
    }

    @Test
    @DisplayName("Una risposta illeggibile vale come servizio non disponibile")
    void rispostaIlleggibile() {
        assertThatThrownBy(() -> geocodificatore.leggi("<html>", "via", "Napoli"))
                .isInstanceOf(LocalizzazioneNonDisponibileException.class);
        assertThatThrownBy(() -> geocodificatore.leggi("{\"features\":{}}", "via", "Napoli"))
                .isInstanceOf(LocalizzazioneNonDisponibileException.class);
    }

    @Test
    @DisplayName("Un servizio irraggiungibile produce l'errore di localizzazione, non un errore generico")
    void servizioIrraggiungibile() {
        assertThatThrownBy(() -> geocodificatore.suggerisci("Via Toledo", "Napoli"))
                .isInstanceOf(LocalizzazioneNonDisponibileException.class);
    }

    @Test
    @DisplayName("Chiede vie e civici nel riquadro della Campania, con il comune nel testo e l'identità di PICUS")
    void richiestaAlServizio() throws IOException {
        List<String> query = new CopyOnWriteArrayList<>();
        List<String> agenti = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api", scambio -> {
            // Come il servizio: il «+» del modulo vale uno spazio.
            query.add(URLDecoder.decode(scambio.getRequestURI().getRawQuery(), StandardCharsets.UTF_8));
            agenti.add(scambio.getRequestHeaders().getFirst("User-Agent"));
            boolean prima = query.size() == 1;
            byte[] corpo = (prima ? "{\"features\":[]}" : "occupato").getBytes(StandardCharsets.UTF_8);
            scambio.sendResponseHeaders(prima ? 200 : 503, corpo.length);
            scambio.getResponseBody().write(corpo);
            scambio.close();
        });
        server.start();
        try {
            var locale = new GeocodificatorePhoton(HttpClient.newHttpClient(), JsonMapper.builder().build(),
                    indirizzo(server), "PICUS (prova)", Duration.ofMillis(10), Duration.ofSeconds(1));
            assertThat(locale.suggerisci("Via Toledo", "Napoli")).isEmpty();
            assertThatThrownBy(() -> locale.suggerisci("Via Chiaia", "Napoli"))
                    .isInstanceOf(LocalizzazioneNonDisponibileException.class);

            assertThat(query.getFirst()).contains("q=Via Toledo, Napoli", "layer=house", "layer=street",
                    "bbox=13.6,39.9,15.9,41.6", "limit=15");
            assertThat(agenti.getFirst()).isEqualTo("PICUS (prova)");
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
            return "{\"features\":[]}";
        });
        // Turni ogni 200 ms e attesa massima di 900 ms: trovano posto 5 ricerche (0, 200, 400, 600 e 800 ms).
        var locale = new GeocodificatorePhoton(HttpClient.newHttpClient(), JsonMapper.builder().build(),
                indirizzo(server), "prova", Duration.ofMillis(200), Duration.ofMillis(900));
        ExecutorService esecutore = Executors.newFixedThreadPool(20);
        try {
            var via = new CountDownLatch(1);
            List<Future<Boolean>> esiti = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                String testo = "Via Toledo " + (i + 1);
                esiti.add(esecutore.submit(() -> {
                    via.await();
                    try {
                        locale.suggerisci(testo, "Napoli");
                        return true;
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
    @DisplayName("Una ricerca già fatta, anche scritta in modo diverso, non interroga di nuovo il servizio")
    void ricercheInCache() throws Exception {
        AtomicInteger chiamate = new AtomicInteger();
        HttpServer server = servizio(query -> {
            chiamate.incrementAndGet();
            return "{\"features\":[" + civico("Via Toledo", "156", "Napoli", null, null, 14.25, 40.84) + "]}";
        });
        var locale = new GeocodificatorePhoton(HttpClient.newHttpClient(), JsonMapper.builder().build(),
                indirizzo(server), "prova", Duration.ofMillis(10), Duration.ofSeconds(1));
        try {
            assertThat(locale.suggerisci("Via Toledo 156", "Napoli")).hasSize(1);
            assertThat(locale.suggerisci("via  TOLEDO 156 ", "Napoli")).hasSize(1);
            assertThat(chiamate.get()).as("stessa ricerca, scritta in modo diverso").isEqualTo(1);

            assertThat(locale.suggerisci("Via Toledo 156", "Pozzuoli")).isEmpty();
            assertThat(chiamate.get()).as("stessa via in un altro comune").isEqualTo(2);
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Una ricerca senza risultati non resta in cache: la volta dopo si chiede di nuovo al servizio")
    void risultatiVuotiNonInCache() throws Exception {
        AtomicInteger chiamate = new AtomicInteger();
        HttpServer server = servizio(query -> chiamate.incrementAndGet() == 1 ? "{\"features\":[]}"
                : "{\"features\":[" + civico("Via Toledo", "156", "Napoli", null, null, 14.25, 40.84) + "]}");
        var locale = new GeocodificatorePhoton(HttpClient.newHttpClient(), JsonMapper.builder().build(),
                indirizzo(server), "prova", Duration.ofMillis(10), Duration.ofSeconds(1));
        try {
            assertThat(locale.suggerisci("Via Toledo 156", "Napoli")).isEmpty();
            assertThat(locale.suggerisci("Via Toledo 156", "Napoli")).hasSize(1);
            assertThat(locale.suggerisci("Via Toledo 156", "Napoli")).hasSize(1);
            assertThat(chiamate.get()).as("la risposta vuota non si riusa, quella piena sì").isEqualTo(2);
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Lo stesso riquadro della Campania delimita la richiesta e scarta i punti fuori regione")
    void riquadroUnico() {
        Riquadro campania = Riquadro.CAMPANIA;

        assertThat(campania.comeBbox()).isEqualTo("13.6,39.9,15.9,41.6");
        assertThat(new Coordinate(40.84, 14.25).inCampania()).isTrue();
        assertThat(new Coordinate(39.9, 13.6).inCampania()).as("bordo sud-ovest").isTrue();
        assertThat(new Coordinate(41.6, 15.9).inCampania()).as("bordo nord-est").isTrue();
        assertThat(new Coordinate(41.9, 12.5).inCampania()).as("Roma").isFalse();
        assertThat(new Coordinate(39.89, 14.0).inCampania()).isFalse();
    }

    private static String civico(String via, String numero, String comune, String cap, String quartiere,
            double lon, double lat) {
        return "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[" + lon + "," + lat + "]},"
                + "\"properties\":{\"type\":\"house\",\"countrycode\":\"IT\",\"city\":\"" + comune + "\",\"street\":\""
                + via + "\",\"housenumber\":\"" + numero + "\""
                + (cap == null ? "" : ",\"postcode\":\"" + cap + "\"")
                + (quartiere == null ? "" : ",\"district\":\"" + quartiere + "\"") + "}}";
    }

    private static String via(String nome, String comune, double lon, double lat) {
        return "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[" + lon + "," + lat + "]},"
                + "\"properties\":{\"type\":\"street\",\"countrycode\":\"IT\",\"city\":\"" + comune + "\",\"name\":\""
                + nome + "\"}}";
    }

    /** Servizio locale che risponde 200 con il corpo calcolato dalla query decodificata. */
    private static HttpServer servizio(Function<String, String> risposta) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/api", scambio -> {
            byte[] corpo = risposta.apply(scambio.getRequestURI().getQuery()).getBytes(StandardCharsets.UTF_8);
            scambio.sendResponseHeaders(200, corpo.length);
            scambio.getResponseBody().write(corpo);
            scambio.close();
        });
        server.start();
        return server;
    }

    private static URI indirizzo(HttpServer server) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api");
    }
}
