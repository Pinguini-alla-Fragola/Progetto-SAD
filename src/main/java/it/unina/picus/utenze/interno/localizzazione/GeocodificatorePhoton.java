package it.unina.picus.utenze.interno.localizzazione;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Suggerisce gli indirizzi con Photon, la ricerca mentre si scrive costruita sui dati di OpenStreetMap. Nominatim non
 * si usa più: la sua politica d'uso vieta l'autocompletamento. Al servizio arrivano solo il testo scritto e il nome
 * del comune, mai dati dell'account.
 *
 * <p>Si chiedono solo vie e numeri civici dentro il riquadro della Campania, e si tengono i soli risultati del comune
 * del profilo. Se il testo finisce con un numero civico e la mappa conosce solo la via, il suggerimento è la via con
 * quel numero, nel punto della via.</p>
 *
 * <p>Il servizio pubblico chiede un numero di richieste ragionevole: le ricerche sono distanziate di almeno
 * {@code INTERVALLO_MINIMO} e aspettano il proprio turno per non più di {@code ATTESA_MASSIMA}, oltre sono rifiutate
 * come servizio non disponibile. Le risposte con almeno un indirizzo restano in una cache in memoria di
 * {@value #MAX_RICERCHE_IN_CACHE} voci, dalla meno usata; quelle vuote no, perché possono essere temporanee.</p>
 */
@Component
class GeocodificatorePhoton implements Geocodificatore {

    static final int MAX_RICERCHE_IN_CACHE = 1_000;
    static final int MAX_SUGGERIMENTI = 6;
    /** Si chiedono più risultati di quelli mostrati: alcuni sono di altri comuni e si scartano. */
    private static final int RISULTATI_RICHIESTI = 15;
    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private static final Duration INTERVALLO_MINIMO = Duration.ofMillis(250);
    /** Con il timeout della richiesta, una ricerca tiene occupato il thread al massimo cinque secondi. */
    private static final Duration ATTESA_MASSIMA = Duration.ofSeconds(1);
    /** Suffissi del civico scritti per esteso, come in «12 bis». */
    private static final Set<String> SUFFISSI_CIVICO = Set.of("bis", "ter");
    private static final Pattern NON_LETTERE = Pattern.compile("[^\\p{L}\\p{N}]+");

    private final HttpClient http;
    private final JsonMapper json;
    private final URI indirizzoServizio;
    private final String userAgent;
    private final long intervalloMinimoNanos;
    private final long attesaMassimaNanos;
    // In ordine di uso, dalla voce usata meno di recente; protetta dal proprio monitor.
    private final Map<String, List<IndirizzoTrovato>> ricerche = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<IndirizzoTrovato>> menoRecente) {
            return size() > MAX_RICERCHE_IN_CACHE;
        }
    };
    private boolean turnoPrenotato; // protetto da this
    private long ultimoTurno; // System.nanoTime() dell'ultimo turno prenotato; protetto da this

    @Autowired
    GeocodificatorePhoton(
            @Value("${picus.localizzazione.url}") String indirizzoServizio,
            @Value("${picus.localizzazione.user-agent}") String userAgent) {
        this(HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build(),
                JsonMapper.builder().build(), URI.create(indirizzoServizio), userAgent);
    }

    GeocodificatorePhoton(HttpClient http, JsonMapper json, URI indirizzoServizio, String userAgent) {
        this(http, json, indirizzoServizio, userAgent, INTERVALLO_MINIMO, ATTESA_MASSIMA);
    }

    GeocodificatorePhoton(HttpClient http, JsonMapper json, URI indirizzoServizio, String userAgent,
            Duration intervalloMinimo, Duration attesaMassima) {
        this.http = http;
        this.json = json;
        this.indirizzoServizio = indirizzoServizio;
        this.userAgent = userAgent;
        this.intervalloMinimoNanos = intervalloMinimo.toNanos();
        this.attesaMassimaNanos = attesaMassima.toNanos();
    }

    @Override
    public List<IndirizzoTrovato> suggerisci(String testo, String comune) {
        String chiave = confrontabile(testo) + "|" + confrontabile(comune);
        Optional<List<IndirizzoTrovato>> giaCercati = inCache(chiave);
        if (giaCercati.isPresent()) {
            return giaCercati.get();
        }
        var parametri = new ArrayList<Map.Entry<String, String>>();
        parametri.add(Map.entry("q", testo + ", " + comune));
        parametri.add(Map.entry("limit", Integer.toString(RISULTATI_RICHIESTI)));
        parametri.add(Map.entry("layer", "house"));
        parametri.add(Map.entry("layer", "street"));
        parametri.add(Map.entry("bbox", Riquadro.CAMPANIA.comeBbox()));
        var richiesta = HttpRequest.newBuilder(URI.create(indirizzoServizio + "?" + query(parametri)))
                .timeout(TIMEOUT)
                .header("User-Agent", userAgent)
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            TimeUnit.NANOSECONDS.sleep(prenotaTurno());
            // Durante l'attesa del turno una ricerca uguale può aver già ricevuto la risposta.
            giaCercati = inCache(chiave);
            if (giaCercati.isPresent()) {
                return giaCercati.get();
            }
            HttpResponse<String> risposta = http.send(richiesta, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (risposta.statusCode() != 200) {
                throw new LocalizzazioneNonDisponibileException(
                        new IOException("Risposta " + risposta.statusCode() + " dal servizio di localizzazione"));
            }
            List<IndirizzoTrovato> trovati = leggi(risposta.body(), testo, comune);
            // Una risposta vuota può essere temporanea: si chiede di nuovo invece di ripeterla dalla cache.
            if (!trovati.isEmpty()) {
                synchronized (ricerche) {
                    ricerche.put(chiave, trovati);
                }
            }
            return trovati;
        } catch (IOException e) {
            throw new LocalizzazioneNonDisponibileException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LocalizzazioneNonDisponibileException(e);
        }
    }

    /**
     * Legge la risposta GeoJSON di Photon: tiene vie e civici del comune, in Campania, senza doppioni. Se la via con
     * il civico scritto e un civico della mappa danno lo stesso indirizzo, resta il civico, con il suo punto e il CAP.
     *
     * @param corpo risposta del servizio
     * @param testo testo cercato, per il numero civico di una via senza civici sulla mappa
     * @param comune comune del profilo
     * @return al massimo {@value #MAX_SUGGERIMENTI} indirizzi
     */
    List<IndirizzoTrovato> leggi(String corpo, String testo, String comune) {
        JsonNode risultati;
        try {
            risultati = json.readTree(corpo).path("features");
        } catch (RuntimeException e) {
            throw new LocalizzazioneNonDisponibileException(e);
        }
        if (!risultati.isArray()) {
            throw new LocalizzazioneNonDisponibileException(new IOException("Risposta senza risultati leggibili"));
        }
        String comuneCercato = confrontabile(comune);
        String civicoScritto = civicoFinale(testo);
        // Per etichetta, nell'ordine di Photon; un civico della mappa prende il posto della via con il civico scritto.
        Map<String, Candidato> perEtichetta = new LinkedHashMap<>();
        for (JsonNode risultato : risultati) {
            JsonNode proprieta = risultato.path("properties");
            String paese = testo(proprieta.path("countrycode"));
            boolean altroPaese = paese != null && !"IT".equalsIgnoreCase(paese);
            if (altroPaese || !comuneCercato.equals(confrontabile(testo(proprieta.path("city"))))) {
                continue;
            }
            boolean civico = "house".equals(testo(proprieta.path("type")));
            indirizzo(proprieta, risultato.path("geometry"), civico, civicoScritto).ifPresent(indirizzo ->
                    perEtichetta.merge(confrontabile(indirizzo.indirizzo()), new Candidato(indirizzo, civico),
                            (primo, altro) -> altro.civico() && !primo.civico() ? altro : primo));
        }
        return perEtichetta.values().stream().limit(MAX_SUGGERIMENTI).map(Candidato::indirizzo).toList();
    }

    /** Indirizzo letto da un risultato, con il tipo: civico della mappa oppure via. */
    private record Candidato(IndirizzoTrovato indirizzo, boolean civico) {
    }

    private static Optional<IndirizzoTrovato> indirizzo(JsonNode proprieta, JsonNode geometria, boolean civico,
            String civicoScritto) {
        String via = civico ? testo(proprieta.path("street")) : testo(proprieta.path("name"));
        String numero = civico ? testo(proprieta.path("housenumber")) : civicoScritto;
        JsonNode coordinate = geometria.path("coordinates");
        if (via == null || (civico && numero == null) || !coordinate.isArray() || coordinate.size() != 2
                || !coordinate.get(0).isNumber() || !coordinate.get(1).isNumber()) {
            return Optional.empty();
        }
        var punto = new Coordinate(coordinate.get(1).doubleValue(), coordinate.get(0).doubleValue());
        if (!punto.inCampania()) {
            return Optional.empty();
        }
        String zona = Optional.ofNullable(testo(proprieta.path("district"))).orElse(testo(proprieta.path("locality")));
        return Optional.of(new IndirizzoTrovato(via.strip(), numero == null ? null : numero.strip(),
                testo(proprieta.path("postcode")), zona, punto));
    }

    /**
     * Numero civico con cui finisce il testo, dopo uno spazio o una virgola: 12, 12b, 12/A, 12 bis. Si legge dalla
     * fine verso l'inizio, senza espressioni regolari, così il tempo resta lineare anche con testi lunghi.
     *
     * @return il civico, oppure {@code null} se il testo non finisce con un civico
     */
    static String civicoFinale(String testo) {
        String pulito = testo == null ? "" : testo.strip();
        int barra = pulito.lastIndexOf('/');
        boolean conBarra = barra > 0 && barra < pulito.length() - 1
                && pulito.substring(barra + 1).chars().allMatch(c -> c < 128 && Character.isLetterOrDigit(c));
        int inizio = inizioCivico(pulito, conBarra ? barra : pulito.length());
        return inizio < 0 ? null : pulito.substring(inizio);
    }

    /**
     * @param fine posizione dopo il civico, esclusa l'eventuale parte dopo la barra
     * @return dove comincia il civico (cifre, poi facoltativi uno spazio e «bis», «ter» o una lettera), oppure -1
     */
    private static int inizioCivico(String testo, int fine) {
        int cifre = fine;
        if (fine > 0 && !numero(testo.charAt(fine - 1))) {
            boolean perEsteso = fine >= 3
                    && SUFFISSI_CIVICO.contains(testo.substring(fine - 3, fine).toLowerCase(Locale.ROOT));
            if (!perEsteso && !Character.isLetter(testo.charAt(fine - 1))) {
                return -1;
            }
            cifre = fine - (perEsteso ? 3 : 1);
            if (cifre > 0 && Character.isWhitespace(testo.charAt(cifre - 1))) {
                cifre--;
            }
        }
        int inizio = cifre;
        while (inizio > 0 && numero(testo.charAt(inizio - 1))) {
            inizio--;
        }
        boolean separato = inizio > 0
                && (testo.charAt(inizio - 1) == ',' || Character.isWhitespace(testo.charAt(inizio - 1)));
        return inizio < cifre && separato ? inizio : -1;
    }

    private static boolean numero(char carattere) {
        int tipo = Character.getType(carattere);
        return tipo == Character.DECIMAL_DIGIT_NUMBER || tipo == Character.LETTER_NUMBER
                || tipo == Character.OTHER_NUMBER;
    }

    /**
     * Prenota il primo turno libero, distanziato dal precedente di almeno l'intervallo minimo anche quando più OPT
     * cercano insieme.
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

    private Optional<List<IndirizzoTrovato>> inCache(String chiave) {
        synchronized (ricerche) {
            return Optional.ofNullable(ricerche.get(chiave));
        }
    }

    private static String testo(JsonNode nodo) {
        return nodo.isString() && !nodo.stringValue().isBlank() ? nodo.stringValue() : null;
    }

    /** Stesso testo con maiuscole, accenti, apostrofi o spazi diversi: "Sant'Anastasia" e "sant anastasia". */
    private static String confrontabile(String testo) {
        if (testo == null) {
            return "";
        }
        String senzaAccenti = Normalizer.normalize(testo, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return NON_LETTERE.matcher(senzaAccenti.toLowerCase(Locale.ROOT)).replaceAll(" ").strip();
    }

    private static String query(List<Map.Entry<String, String>> parametri) {
        StringBuilder query = new StringBuilder();
        for (Map.Entry<String, String> parametro : parametri) {
            if (!query.isEmpty()) {
                query.append('&');
            }
            query.append(parametro.getKey()).append('=')
                    .append(URLEncoder.encode(parametro.getValue(), StandardCharsets.UTF_8));
        }
        return query.toString();
    }
}
