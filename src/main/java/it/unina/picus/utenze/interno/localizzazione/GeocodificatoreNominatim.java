package it.unina.picus.utenze.interno.localizzazione;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Converte gli indirizzi con Nominatim (OpenStreetMap). Si usa la ricerca strutturata, che vincola il risultato al
 * comune del profilo, e si rispetta la politica d'uso del servizio: un'identità esplicita dell'applicazione e al
 * massimo una richiesta al secondo. Le OPT salvano la sede di rado, quindi l'attesa non pesa.
 */
@Component
class GeocodificatoreNominatim implements Geocodificatore {

    private static final Duration TIMEOUT = Duration.ofSeconds(6);
    private static final long INTERVALLO_MINIMO_NANOS = Duration.ofMillis(1100).toNanos();

    private final HttpClient http;
    private final JsonMapper json;
    private final URI indirizzoServizio;
    private final String userAgent;
    private long ultimaRichiesta;

    @Autowired
    GeocodificatoreNominatim(
            @Value("${picus.localizzazione.url:https://nominatim.openstreetmap.org/search}") String indirizzoServizio,
            @Value("${picus.localizzazione.user-agent:PICUS/1.0}") String userAgent) {
        this(HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build(),
                JsonMapper.builder().build(), URI.create(indirizzoServizio), userAgent);
    }

    GeocodificatoreNominatim(HttpClient http, JsonMapper json, URI indirizzoServizio, String userAgent) {
        this.http = http;
        this.json = json;
        this.indirizzoServizio = indirizzoServizio;
        this.userAgent = userAgent;
    }

    @Override
    public Optional<Coordinate> cerca(String indirizzo, String comune, String provincia) {
        var parametri = new LinkedHashMap<String, String>();
        parametri.put("street", indirizzo);
        parametri.put("city", comune);
        if (provincia != null && !provincia.isBlank()) {
            parametri.put("county", provincia);
        }
        parametri.put("state", "Campania");
        parametri.put("country", "Italia");
        parametri.put("countrycodes", "it");
        parametri.put("format", "jsonv2");
        parametri.put("limit", "1");
        var richiesta = HttpRequest.newBuilder(URI.create(indirizzoServizio + "?" + query(parametri)))
                .timeout(TIMEOUT)
                .header("User-Agent", userAgent)
                .header("Accept", "application/json")
                .header("Accept-Language", "it")
                .GET()
                .build();
        try {
            attendiTurno();
            HttpResponse<String> risposta = http.send(richiesta, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (risposta.statusCode() != 200) {
                throw new LocalizzazioneNonDisponibileException(
                        new IOException("Risposta " + risposta.statusCode() + " dal servizio di localizzazione"));
            }
            return primoRisultato(risposta.body());
        } catch (IOException e) {
            throw new LocalizzazioneNonDisponibileException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LocalizzazioneNonDisponibileException(e);
        }
    }

    Optional<Coordinate> primoRisultato(String corpo) {
        JsonNode risultati;
        try {
            risultati = json.readTree(corpo);
        } catch (RuntimeException e) {
            throw new LocalizzazioneNonDisponibileException(e);
        }
        if (!risultati.isArray() || risultati.isEmpty()) {
            return Optional.empty();
        }
        JsonNode primo = risultati.get(0);
        try {
            var punto = new Coordinate(Double.parseDouble(primo.path("lat").asString()),
                    Double.parseDouble(primo.path("lon").asString()));
            return punto.inCampania() ? Optional.of(punto) : Optional.empty();
        } catch (NumberFormatException e) {
            throw new LocalizzazioneNonDisponibileException(e);
        }
    }

    /** Distanzia le richieste di almeno un secondo, anche quando più OPT salvano la sede insieme. */
    private synchronized void attendiTurno() throws InterruptedException {
        while (ultimaRichiesta != 0) {
            long attesa = INTERVALLO_MINIMO_NANOS - (System.nanoTime() - ultimaRichiesta);
            if (attesa <= 0) {
                break;
            }
            // Il monitor viene rilasciato durante l'attesa, quindi al risveglio serve un nuovo controllo.
            TimeUnit.NANOSECONDS.timedWait(this, attesa);
        }
        ultimaRichiesta = System.nanoTime();
    }

    private static String query(Map<String, String> parametri) {
        return parametri.entrySet().stream()
                .map(voce -> voce.getKey() + "=" + URLEncoder.encode(voce.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }
}
