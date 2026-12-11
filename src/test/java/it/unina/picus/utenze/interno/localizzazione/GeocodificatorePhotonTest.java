package it.unina.picus.utenze.interno.localizzazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.sun.net.httpserver.HttpHandler;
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
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore.Coordinate;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore.IndirizzoTrovato;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore.Riquadro;
import tools.jackson.databind.json.JsonMapper;

@Tag("unit")
@DisplayName("Suggerimenti degli indirizzi con Photon")
class GeocodificatorePhotonTest {

    /** Turni brevi per i test che non misurano la coda. */
    private static final Duration TURNO_BREVE = Duration.ofMillis(10);
    private static final Duration ATTESA_BREVE = Duration.ofSeconds(1);
    /** Oltre questo tempo l'esame del civico non è più lineare. */
    private static final Duration TEMPO_LINEARE = Duration.ofSeconds(2);
    private static final int LUNGHEZZA_TESTO_LUNGO = 100_000;
    private static final int RICERCHE_INSIEME = 20;
    private static final String NESSUN_RISULTATO = "{\"features\":[]}";

    private final GeocodificatorePhoton geocodificatore = new GeocodificatorePhoton(
            HttpClient.newHttpClient(), JsonMapper.builder().build(), URI.create("http://localhost:1/api"), "prova");

    /** Servizi locali avviati dal test, fermati alla fine. */
    private final List<HttpServer> servizi = new ArrayList<>();

    @AfterEach
    void fermaServizi() {
        servizi.forEach(server -> server.stop(0));
    }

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
        String risposta = risposta(List.of(via("Via dell'Epomeo", "Napoli", 14.18, 40.85)));

        assertThat(geocodificatore.leggi(risposta, "via dell'epomeo, 45/B", "napoli"))
                .extracting(IndirizzoTrovato::indirizzo).containsExactly("Via dell'Epomeo 45/B");
    }

    @ParameterizedTest(name = "il civico arriva prima della via: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("Se la via con il civico scritto e il civico della mappa coincidono, resta il civico, "
            + "in qualsiasi ordine")
    void civicoDellaMappaPrimaDellaVia(boolean civicoPrima) {
        String strada = via("Via Toledo", "Napoli", 14.2484, 40.8434);
        String numero = civico("Via Toledo", "156", "Napoli", "80134", "Montecalvario", 14.2488, 40.8413);
        String risposta = risposta(civicoPrima ? List.of(numero, strada) : List.of(strada, numero));

        assertThat(geocodificatore.leggi(risposta, "via toledo 156", "Napoli")).containsExactly(
                new IndirizzoTrovato("Via Toledo", "156", "80134", "Montecalvario", new Coordinate(40.8413, 14.2488)));
    }

    @Test
    @DisplayName("Il civico della mappa vince anche se arriva dopo i primi sei risultati, e tiene il posto della via")
    void civicoDellaMappaOltreIlLimite() {
        // La via, poi sei civici 156a…156f, poi il civico cercato.
        Stream<String> civiciConLettera = IntStream.range(0, GeocodificatorePhoton.MAX_SUGGERIMENTI)
                .mapToObj(n -> civico("Via Toledo", "156" + (char) ('a' + n), "Napoli", null, null, 14.25, 40.84));
        List<String> risultati = Stream.of(Stream.of(via("Via Toledo", "Napoli", 14.2484, 40.8434)), civiciConLettera,
                Stream.of(civico("Via Toledo", "156", "Napoli", "80134", null, 14.2488, 40.8413)))
                .flatMap(Function.identity()).toList();

        List<IndirizzoTrovato> trovati = geocodificatore.leggi(risposta(risultati), "via toledo 156", "Napoli");

        assertThat(trovati).hasSize(GeocodificatorePhoton.MAX_SUGGERIMENTI);
        assertThat(trovati.getFirst()).as("il civico cercato al posto della via").isEqualTo(
                new IndirizzoTrovato("Via Toledo", "156", "80134", null, new Coordinate(40.8413, 14.2488)));
    }

    @Test
    @DisplayName("Il comune si confronta senza badare a maiuscole, accenti e apostrofi")
    void comuneConfrontabile() {
        String risposta = risposta(List.of(civico("Via Roma", "1", "Sant’Anastasia", null, null, 14.40, 40.87)));

        assertThat(geocodificatore.leggi(risposta, "via roma 1", "Sant'Anastasia")).as("stesso comune").hasSize(1);
        assertThat(geocodificatore.leggi(risposta, "via roma 1", "Santa Maria Capua Vetere")).as("altro comune")
                .isEmpty();
    }

    @Test
    @DisplayName("Al massimo sei suggerimenti")
    void alMassimoSei() {
        List<String> dieciCivici = IntStream.rangeClosed(1, 10)
                .mapToObj(n -> civico("Via Toledo", Integer.toString(n), "Napoli", null, null, 14.25, 40.84)).toList();

        assertThat(geocodificatore.leggi(risposta(dieciCivici), "via toledo", "Napoli"))
                .hasSize(GeocodificatorePhoton.MAX_SUGGERIMENTI);
    }

    @ParameterizedTest(name = "\"{0}\" finisce con il civico \"{1}\"")
    @CsvSource(delimiter = '|', nullValues = "-", value = {
            "Via Toledo 156|156", "Via Toledo, 12b|12b", "Via Toledo 12/A|12/A", "Via Toledo 12 bis|12 bis",
            "Via Toledo 12BIS|12BIS", "Via Toledo 3 12b|12b", "Via A/B 12|12", "Via Toledo 12/|-",
            "Via Toledo 12  bis|-", "Via Toledo|-", "Via IV Novembre|-", "156|-"})
    @DisplayName("Il civico è l'ultima parte del testo, se ha la forma di un civico")
    void civicoFinale(String testo, String civico) {
        assertThat(GeocodificatorePhoton.civicoFinale(testo)).isEqualTo(civico);
    }

    @ParameterizedTest(name = "molti «{0}» prima della fine")
    @CsvSource(delimiter = '|', value = {"'\t'|Via|x", "1|'Via '|x!"})
    @DisplayName("Un testo lungo, con molti spazi o molte cifre, si esamina in tempo lineare")
    void civicoFinaleSenzaRitorniIndietro(String ripetuto, String inizio, String fine) {
        String testo = inizio + ripetuto.repeat(LUNGHEZZA_TESTO_LUNGO) + fine;

        // Un ritorno indietro esponenziale non finirebbe: il test si ferma dopo il tempo massimo.
        assertThat(CompletableFuture.supplyAsync(() -> GeocodificatorePhoton.civicoFinale(testo)))
                .succeedsWithin(TEMPO_LINEARE)
                .isNull();
    }

    @ParameterizedTest(name = "«{0}»")
    @ValueSource(strings = {"<html>", "{\"features\":{}}"})
    @DisplayName("Una risposta illeggibile vale come servizio non disponibile")
    void rispostaIlleggibile(String risposta) {
        assertThatThrownBy(() -> geocodificatore.leggi(risposta, "via", "Napoli"))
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
        HttpServer server = avvia(scambio -> {
            // Come il servizio: il «+» del modulo vale uno spazio.
            query.add(URLDecoder.decode(scambio.getRequestURI().getRawQuery(), StandardCharsets.UTF_8));
            agenti.add(scambio.getRequestHeaders().getFirst("User-Agent"));
            boolean prima = query.size() == 1;
            byte[] corpo = (prima ? NESSUN_RISULTATO : "occupato").getBytes(StandardCharsets.UTF_8);
            scambio.sendResponseHeaders(prima ? 200 : 503, corpo.length);
            scambio.getResponseBody().write(corpo);
            scambio.close();
        });
        var locale = new GeocodificatorePhoton(HttpClient.newHttpClient(), JsonMapper.builder().build(),
                indirizzo(server), "PICUS (prova)", TURNO_BREVE, ATTESA_BREVE);

        assertThat(locale.suggerisci("Via Toledo", "Napoli")).isEmpty();
        assertThatThrownBy(() -> locale.suggerisci("Via Chiaia", "Napoli"))
                .as("un servizio che risponde con un errore")
                .isInstanceOf(LocalizzazioneNonDisponibileException.class);
        assertThat(query.getFirst()).contains("q=Via Toledo, Napoli", "layer=house", "layer=street",
                "bbox=13.6,39.9,15.9,41.6", "limit=15");
        assertThat(agenti.getFirst()).isEqualTo("PICUS (prova)");
    }

    @Test
    @DisplayName("Con molte ricerche insieme ne attendono il turno solo poche: le altre sono rifiutate subito")
    void codaDelleRicercheLimitata() throws IOException {
        AtomicInteger chiamate = new AtomicInteger();
        HttpServer server = servizio(query -> {
            chiamate.incrementAndGet();
            return NESSUN_RISULTATO;
        });
        // Turni ogni 200 ms e attesa massima di 900 ms: trovano posto 5 ricerche (0, 200, 400, 600 e 800 ms).
        var locale = new GeocodificatorePhoton(HttpClient.newHttpClient(), JsonMapper.builder().build(),
                indirizzo(server), "prova", Duration.ofMillis(200), Duration.ofMillis(900));
        ExecutorService esecutore = Executors.newFixedThreadPool(RICERCHE_INSIEME);
        try {
            var via = new CountDownLatch(1);
            // Ogni ricerca restituisce l'errore ricevuto, o null se è riuscita.
            List<CompletableFuture<Throwable>> esiti = IntStream.rangeClosed(1, RICERCHE_INSIEME)
                    .mapToObj(n -> CompletableFuture.supplyAsync(() -> catchThrowable(() -> {
                        via.await();
                        locale.suggerisci("Via Toledo " + n, "Napoli");
                    }), esecutore))
                    .toList();
            via.countDown();
            List<Throwable> errori = esiti.stream().map(CompletableFuture::join).toList();

            assertThat(chiamate.get()).as("chiamate al servizio esterno").isEqualTo(5);
            assertThat(errori).as("ricerche riuscite").filteredOn(Objects::isNull).hasSize(5);
            assertThat(errori).as("ricerche rifiutate").filteredOn(Objects::nonNull)
                    .hasSize(RICERCHE_INSIEME - 5)
                    .allSatisfy(errore -> assertThat(errore).isInstanceOf(LocalizzazioneNonDisponibileException.class));
        } finally {
            esecutore.shutdownNow();
        }
    }

    @Test
    @DisplayName("Una ricerca già fatta, anche scritta in modo diverso, non interroga di nuovo il servizio")
    void ricercheInCache() throws IOException {
        AtomicInteger chiamate = new AtomicInteger();
        HttpServer server = servizio(query -> {
            chiamate.incrementAndGet();
            return risposta(List.of(civico("Via Toledo", "156", "Napoli", null, null, 14.25, 40.84)));
        });
        var locale = new GeocodificatorePhoton(HttpClient.newHttpClient(), JsonMapper.builder().build(),
                indirizzo(server), "prova", TURNO_BREVE, ATTESA_BREVE);

        assertThat(locale.suggerisci("Via Toledo 156", "Napoli")).hasSize(1);
        assertThat(locale.suggerisci("via  TOLEDO 156 ", "Napoli")).hasSize(1);
        assertThat(chiamate.get()).as("stessa ricerca, scritta in modo diverso").isEqualTo(1);

        assertThat(locale.suggerisci("Via Toledo 156", "Pozzuoli")).isEmpty();
        assertThat(chiamate.get()).as("stessa via in un altro comune").isEqualTo(2);
    }

    @Test
    @DisplayName("Una ricerca senza risultati non resta in cache: la volta dopo si chiede di nuovo al servizio")
    void risultatiVuotiNonInCache() throws IOException {
        AtomicInteger chiamate = new AtomicInteger();
        HttpServer server = servizio(query -> chiamate.incrementAndGet() == 1 ? NESSUN_RISULTATO
                : risposta(List.of(civico("Via Toledo", "156", "Napoli", null, null, 14.25, 40.84))));
        var locale = new GeocodificatorePhoton(HttpClient.newHttpClient(), JsonMapper.builder().build(),
                indirizzo(server), "prova", TURNO_BREVE, ATTESA_BREVE);

        assertThat(locale.suggerisci("Via Toledo 156", "Napoli")).as("prima ricerca, vuota").isEmpty();
        assertThat(locale.suggerisci("Via Toledo 156", "Napoli")).as("seconda ricerca, al servizio").hasSize(1);
        assertThat(locale.suggerisci("Via Toledo 156", "Napoli")).as("terza ricerca, dalla cache").hasSize(1);
        assertThat(chiamate.get()).as("la risposta vuota non si riusa, quella piena sì").isEqualTo(2);
    }

    @Test
    @DisplayName("Lo stesso riquadro della Campania delimita la richiesta")
    void riquadroDellaRichiesta() {
        assertThat(Riquadro.CAMPANIA.comeBbox()).isEqualTo("13.6,39.9,15.9,41.6");
    }

    @ParameterizedTest(name = "{0}: ({1}, {2})")
    @CsvSource({
        "Napoli, 40.84, 14.25, true",
        "bordo sud-ovest, 39.9, 13.6, true",
        "bordo nord-est, 41.6, 15.9, true",
        "Roma, 41.9, 12.5, false",
        "appena a sud, 39.89, 14.0, false"
    })
    @DisplayName("Il riquadro della Campania, bordi compresi, scarta i punti fuori regione")
    void puntiInCampania(String luogo, double latitudine, double longitudine, boolean inCampania) {
        assertThat(new Coordinate(latitudine, longitudine).inCampania()).isEqualTo(inCampania);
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

    private static String risposta(List<String> risultati) {
        return "{\"features\":[" + String.join(",", risultati) + "]}";
    }

    /** Servizio locale che risponde 200 con il corpo calcolato dalla query decodificata. */
    private HttpServer servizio(Function<String, String> risposta) throws IOException {
        HttpServer server = avvia(scambio -> {
            byte[] corpo = risposta.apply(scambio.getRequestURI().getQuery()).getBytes(StandardCharsets.UTF_8);
            scambio.sendResponseHeaders(200, corpo.length);
            scambio.getResponseBody().write(corpo);
            scambio.close();
        });
        return server;
    }

    private HttpServer avvia(HttpHandler gestore) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/api", gestore);
        server.start();
        servizi.add(server);
        return server;
    }

    private static URI indirizzo(HttpServer server) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api");
    }
}
