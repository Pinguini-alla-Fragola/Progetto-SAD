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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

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
}
