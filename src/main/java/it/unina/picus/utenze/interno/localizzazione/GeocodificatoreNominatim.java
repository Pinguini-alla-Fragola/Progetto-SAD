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
import java.util.Locale;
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
 * comune del profilo, e si rispetta la politica d'uso del servizio: un'identità esplicita dell'applicazione, al
 * massimo una richiesta al secondo e i risultati conservati in cache.
 *
 * <p>Le ricerche aspettano il proprio turno, ma per non più di {@code ATTESA_MASSIMA}: oltre, sono rifiutate subito
 * come servizio non disponibile. Così le ricerche in coda, e i thread del server che le attendono, restano poche
 * anche se molte OPT salvano la sede insieme. Gli indirizzi trovati restano in una cache in memoria di
 * {@value #MAX_INDIRIZZI_IN_CACHE} voci, dalla meno usata; quelli non trovati si cercano di nuovo, perché l'OPT li
 * corregge.</p>
 */
@Component
class GeocodificatoreNominatim implements Geocodificatore {

    static final int MAX_INDIRIZZI_IN_CACHE = 1_000;
    private static final Duration TIMEOUT = Duration.ofSeconds(6);
    private static final Duration INTERVALLO_MINIMO = Duration.ofMillis(1100);
    private static final Duration ATTESA_MASSIMA = Duration.ofSeconds(5);

    private final HttpClient http;
    private final JsonMapper json;
    private final URI indirizzoServizio;
    private final String userAgent;
    private final long intervalloMinimoNanos;
    private final long attesaMassimaNanos;
    // In ordine di uso, dalla voce usata meno di recente; protetta dal proprio monitor.
    private final Map<String, Coordinate> trovati = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Coordinate> menoRecente) {
            return size() > MAX_INDIRIZZI_IN_CACHE;
        }
    };
    private boolean turnoPrenotato; // protetto da this
    private long ultimoTurno; // System.nanoTime() dell'ultimo turno prenotato; protetto da this

    @Autowired
    GeocodificatoreNominatim(
            @Value("${picus.localizzazione.url:https://nominatim.openstreetmap.org/search}") String indirizzoServizio,
            @Value("${picus.localizzazione.user-agent:PICUS/1.0}") String userAgent) {
        this(HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build(),
                JsonMapper.builder().build(), URI.create(indirizzoServizio), userAgent);
    }

    GeocodificatoreNominatim(HttpClient http, JsonMapper json, URI indirizzoServizio, String userAgent) {
        this(http, json, indirizzoServizio, userAgent, INTERVALLO_MINIMO, ATTESA_MASSIMA);
    }

    GeocodificatoreNominatim(HttpClient http, JsonMapper json, URI indirizzoServizio, String userAgent,
            Duration intervalloMinimo, Duration attesaMassima) {
        this.http = http;
        this.json = json;
        this.indirizzoServizio = indirizzoServizio;
        this.userAgent = userAgent;
        this.intervalloMinimoNanos = intervalloMinimo.toNanos();
        this.attesaMassimaNanos = attesaMassima.toNanos();
    }

    @Override
    public Optional<Coordinate> cerca(String indirizzo, String comune, String provincia) {
        String chiave = chiave(indirizzo, comune, provincia);
        Optional<Coordinate> giaTrovato = inCache(chiave);
        if (giaTrovato.isPresent()) {
            return giaTrovato;
        }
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
            TimeUnit.NANOSECONDS.sleep(prenotaTurno());
            // Durante l'attesa del turno una ricerca uguale può aver già trovato l'indirizzo.
            giaTrovato = inCache(chiave);
            if (giaTrovato.isPresent()) {
                return giaTrovato;
            }
            HttpResponse<String> risposta = http.send(richiesta, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (risposta.statusCode() != 200) {
                throw new LocalizzazioneNonDisponibileException(
                        new IOException("Risposta " + risposta.statusCode() + " dal servizio di localizzazione"));
            }
            var trovato = primoRisultato(risposta.body());
            trovato.ifPresent(punto -> {
                synchronized (trovati) {
                    trovati.put(chiave, punto);
                }
            });
            return trovato;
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

    /**
     * Prenota il primo turno libero, distanziato dal precedente di almeno l'intervallo minimo anche quando più OPT
     * salvano la sede insieme.
     *
     * @return nanosecondi da attendere prima della richiesta
     * @throws LocalizzazioneNonDisponibileException se il turno libero è oltre l'attesa massima
     */
    private synchronized long prenotaTurno() {
        long ora = System.nanoTime();
        long turno = ora;
        if (turnoPrenotato && ultimoTurno + intervalloMinimoNanos - ora > 0) {
            turno = ultimoTurno + intervalloMinimoNanos;
        }
        if (turno - ora > attesaMassimaNanos) {
            throw new LocalizzazioneNonDisponibileException(
                    new IOException("Troppe ricerche in attesa del servizio di localizzazione"));
        }
        turnoPrenotato = true;
        ultimoTurno = turno;
        return turno - ora;
    }

    private Optional<Coordinate> inCache(String chiave) {
        synchronized (trovati) {
            return Optional.ofNullable(trovati.get(chiave));
        }
    }

    /** Lo stesso indirizzo dà la stessa chiave anche con maiuscole o spazi diversi. */
    private static String chiave(String indirizzo, String comune, String provincia) {
        return String.join("|", normalizza(indirizzo), normalizza(comune), normalizza(provincia));
    }

    private static String normalizza(String testo) {
        return testo == null ? "" : testo.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String query(Map<String, String> parametri) {
        return parametri.entrySet().stream()
                .map(voce -> voce.getKey() + "=" + URLEncoder.encode(voce.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }
}
