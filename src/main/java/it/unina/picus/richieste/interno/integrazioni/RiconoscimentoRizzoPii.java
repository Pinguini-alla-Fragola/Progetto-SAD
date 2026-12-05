package it.unina.picus.richieste.interno.integrazioni;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.interno.applicazione.RiconoscimentoDatiPersonali;
import it.unina.picus.richieste.interno.dominio.CategoriaDatoPersonale;
import it.unina.picus.richieste.interno.dominio.DescrizioneOscurata;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.DatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.Testo;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Riconoscimento dei dati personali con RizzoPII (modello {@code rizzoaiacademy/rizzo-pii-0.3B}), eseguito nel
 * container {@code picus-oscuramento} sulla rete interna di Docker Compose, che non ha accesso a internet.
 *
 * <p>La descrizione va a {@code POST /analyze} senza dizionario di ripristino: per ogni dato la risposta riporta solo
 * tipo e segnaposto numerato, mai il valore. I tipi che danno il contesto senza identificare una persona sono esclusi
 * dalla sostituzione già nel servizio. La risposta è accettata solo se conserva il testo inviato
 * ({@link DescrizioneOscurata#conservaIlTesto}); timeout, errori e risposte non valide rifiutano l'invio. Il log
 * riporta solo il motivo del rifiuto, mai la descrizione né la risposta.</p>
 */
final class RiconoscimentoRizzoPii implements RiconoscimentoDatiPersonali {
    private static final Logger LOG = LoggerFactory.getLogger(RiconoscimentoRizzoPii.class);

    /** Tipi di RizzoPII sostituiti, con la categoria del segnaposto. Un tipo non elencato diventa {@code ALTRO}. */
    static final Map<String, CategoriaDatoPersonale> CATEGORIE = Map.of(
            "FULLNAME", CategoriaDatoPersonale.PERSONA,
            "STREET", CategoriaDatoPersonale.INDIRIZZO,
            "EMAIL", CategoriaDatoPersonale.EMAIL,
            "TELEPHONENUM", CategoriaDatoPersonale.TELEFONO,
            "CF", CategoriaDatoPersonale.CODICE_FISCALE,
            "PIVA", CategoriaDatoPersonale.PARTITA_IVA,
            "ID_DOC", CategoriaDatoPersonale.DOCUMENTO,
            "IBAN", CategoriaDatoPersonale.IBAN,
            "CREDITCARDNUMBER", CategoriaDatoPersonale.CARTA_DI_PAGAMENTO,
            "TARGA", CategoriaDatoPersonale.TARGA);
    /** Tipi lasciati in chiaro: date, età, importi, luoghi, civici e organizzazioni danno il contesto del bisogno. */
    static final List<String> TIPI_IN_CHIARO = List.of("AGE", "GENDER", "DATE", "TIME", "BUILDINGNUM", "ZIPCODE",
            "CITY", "PROVINCE", "AMOUNT", "ORG", "DOCID", "CATASTO", "URL");
    /** La risposta per una descrizione ammessa resta ben sotto questo limite. */
    static final long MASSIMA_RISPOSTA = 256L * 1024;
    /** Attesa massima del controllo di disponibilità, che precede la compilazione del modulo. */
    static final Duration MASSIMA_ATTESA_SALUTE = Duration.ofSeconds(2);

    private final HttpClient http;
    private final JsonMapper json;
    private final URI analisi;
    private final URI salute;
    private final Duration timeout;

    /**
     * Crea il client del servizio.
     *
     * @param servizio indirizzo del servizio, per esempio {@code http://picus-oscuramento:5005}
     * @param timeout attesa massima di una risposta, connessione compresa
     */
    RiconoscimentoRizzoPii(URI servizio, Duration timeout) {
        // Nessun proxy: la descrizione va solo al servizio sulla rete interna, mai a un intermediario.
        this(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .proxy(HttpClient.Builder.NO_PROXY)
                .build(), JsonMapper.builder().build(), servizio, timeout);
    }

    RiconoscimentoRizzoPii(HttpClient http, JsonMapper json, URI servizio, Duration timeout) {
        this.http = http;
        this.json = json;
        String base = StringUtils.trimTrailingCharacter(servizio.toString(), '/');
        this.analisi = URI.create(base + "/analyze");
        this.salute = URI.create(base + "/health");
        this.timeout = timeout;
    }

    @Override
    public List<FrammentoDescrizione> scomponi(String descrizione) {
        Bordi bordi = Bordi.di(descrizione);
        if (bordi.interno().isEmpty()) {
            return List.of(new Testo(descrizione));
        }
        return bordi.intorno(analizza(bordi.interno()));
    }

    /**
     * {@inheritDoc}
     *
     * <p>Interroga {@code GET /health}, che risponde 200 solo a modello caricato, e attende al più
     * {@link #MASSIMA_ATTESA_SALUTE} o il timeout dell'analisi, se più breve.</p>
     */
    @Override
    public boolean disponibile() {
        Duration attesa = timeout.compareTo(MASSIMA_ATTESA_SALUTE) < 0 ? timeout : MASSIMA_ATTESA_SALUTE;
        HttpRequest richiesta = HttpRequest.newBuilder(salute).timeout(attesa).GET().build();
        CompletableFuture<HttpResponse<Void>> risposta =
                http.sendAsync(richiesta, HttpResponse.BodyHandlers.discarding());
        try {
            int stato = risposta.get(attesa.toMillis(), TimeUnit.MILLISECONDS).statusCode();
            if (stato == 200) {
                return true;
            }
            LOG.warn("Servizio di oscuramento non disponibile: risposta HTTP {}", stato);
        } catch (TimeoutException e) {
            risposta.cancel(true);
            LOG.warn("Servizio di oscuramento non disponibile: {}", scaduto(attesa));
        } catch (ExecutionException e) {
            LOG.warn("Servizio di oscuramento non disponibile: {}", motivo(e.getCause(), attesa));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return false;
    }

    private List<FrammentoDescrizione> analizza(String descrizione) {
        HttpResponse<String> risposta = attendi(http.sendAsync(richiesta(descrizione), RiconoscimentoRizzoPii::corpo));
        if (risposta.statusCode() != 200) {
            throw nonDisponibile("risposta HTTP " + risposta.statusCode());
        }
        List<FrammentoDescrizione> frammenti = leggi(risposta.body()).flatMap(RispostaAnalisi::frammenti)
                .orElseThrow(() -> nonDisponibile("risposta senza segmenti validi"));
        if (!DescrizioneOscurata.conservaIlTesto(descrizione, frammenti)) {
            throw nonDisponibile("risposta incoerente con il testo inviato");
        }
        return frammenti;
    }

    private HttpRequest richiesta(String descrizione) {
        String corpo = json.writeValueAsString(new RichiestaAnalisi(descrizione, false, TIPI_IN_CHIARO));
        return HttpRequest.newBuilder(analisi)
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(corpo, StandardCharsets.UTF_8))
                .build();
    }

    /** Il corpo si legge solo se dichiara una lunghezza entro il limite; altrimenti si scarta e resta {@code null}. */
    private static HttpResponse.BodySubscriber<String> corpo(HttpResponse.ResponseInfo informazioni) {
        long lunghezza = informazioni.headers().firstValueAsLong("Content-Length").orElse(-1);
        return lunghezza < 0 || lunghezza > MASSIMA_RISPOSTA
                ? HttpResponse.BodySubscribers.replacing(null)
                : HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
    }

    /** Attende la risposta per al più il timeout, dalla connessione all'ultimo byte. */
    private HttpResponse<String> attendi(CompletableFuture<HttpResponse<String>> risposta) {
        try {
            return risposta.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            risposta.cancel(true);
            throw nonDisponibile(scaduto(timeout));
        } catch (ExecutionException e) {
            throw nonDisponibile(motivo(e.getCause(), timeout));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw nonDisponibile("attesa interrotta");
        }
    }

    /**
     * La richiesta HTTP e l'attesa scadono dopo la stessa durata: se scatta prima la richiesta, il motivo resta quello
     * del timeout.
     */
    private static String motivo(Throwable causa, Duration attesa) {
        return causa instanceof HttpTimeoutException
                ? scaduto(attesa)
                : "servizio non raggiungibile (" + causa.getClass().getSimpleName() + ")";
    }

    private static String scaduto(Duration attesa) {
        return "nessuna risposta entro " + attesa.toMillis() + " ms";
    }

    /** Il JSON {@code null} è una risposta valida per Jackson ma senza segmenti: resta vuota. */
    private Optional<RispostaAnalisi> leggi(String corpo) {
        if (corpo == null) {
            throw nonDisponibile("risposta senza lunghezza o oltre " + MASSIMA_RISPOSTA + " byte");
        }
        try {
            return Optional.ofNullable(json.readValue(corpo, RispostaAnalisi.class));
        } catch (JacksonException e) {
            throw nonDisponibile("risposta non leggibile");
        }
    }

    private static OscuramentoNonDisponibileException nonDisponibile(String motivo) {
        LOG.warn("Descrizione non oscurata, invio rifiutato: {}", motivo);
        return new OscuramentoNonDisponibileException();
    }

    /**
     * Spazi ai bordi della descrizione. Il servizio li toglie prima dell'analisi, compresi quelli non separabili che
     * {@link String#strip} conserva: si inviano solo i caratteri interni e i bordi tornano intorno ai frammenti, così
     * la risposta copre esattamente il testo inviato.
     *
     * @param prima spazi iniziali
     * @param interno testo da analizzare
     * @param dopo spazi finali
     */
    record Bordi(String prima, String interno, String dopo) {

        static Bordi di(String testo) {
            int inizio = 0;
            int fine = testo.length();
            while (inizio < fine && spazio(testo.charAt(inizio))) {
                inizio++;
            }
            while (fine > inizio && spazio(testo.charAt(fine - 1))) {
                fine--;
            }
            return new Bordi(testo.substring(0, inizio), testo.substring(inizio, fine), testo.substring(fine));
        }

        /** Gli stessi caratteri che toglie {@code str.strip()} di Python, usato dal servizio (U+0085 compreso). */
        private static boolean spazio(char carattere) {
            return Character.isWhitespace(carattere) || Character.isSpaceChar(carattere) || carattere == '\u0085';
        }

        List<FrammentoDescrizione> intorno(List<FrammentoDescrizione> frammenti) {
            if (prima.isEmpty() && dopo.isEmpty()) {
                return frammenti;
            }
            List<FrammentoDescrizione> tutti = new ArrayList<>(frammenti.size() + 2);
            if (!prima.isEmpty()) {
                tutti.add(new Testo(prima));
            }
            tutti.addAll(frammenti);
            if (!dopo.isEmpty()) {
                tutti.add(new Testo(dopo));
            }
            return tutti;
        }

        @Override
        public String toString() {
            return "Bordi[" + prima.length() + "+" + interno.length() + "+" + dopo.length() + " caratteri]";
        }
    }

    /**
     * Corpo di {@code POST /analyze}.
     *
     * @param text descrizione da analizzare
     * @param includeMapping sempre {@code false}: niente dizionario dei valori nella risposta
     * @param excludeTags tipi da lasciare in chiaro
     */
    record RichiestaAnalisi(
            String text,
            @JsonProperty("include_mapping") boolean includeMapping,
            @JsonProperty("exclude_tags") List<String> excludeTags) {

        @Override
        public String toString() {
            return "RichiestaAnalisi[" + text.length() + " caratteri]";
        }
    }

    /**
     * Risposta di {@code POST /analyze}: servono solo i segmenti.
     *
     * @param segments testo da conservare e dati riconosciuti, nell'ordine
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record RispostaAnalisi(List<Segmento> segments) {

        /** Frammenti dei segmenti, se sono tutti validi e almeno uno. */
        Optional<List<FrammentoDescrizione>> frammenti() {
            if (segments == null || segments.isEmpty()) {
                return Optional.empty();
            }
            List<FrammentoDescrizione> frammenti = new ArrayList<>(segments.size());
            for (Segmento segmento : segments) {
                Optional<FrammentoDescrizione> frammento = segmento == null ? Optional.empty() : segmento.frammento();
                if (frammento.isEmpty()) {
                    return Optional.empty();
                }
                frammenti.add(frammento.get());
            }
            return Optional.of(frammenti);
        }
    }

    /**
     * Segmento della risposta: testo da conservare ({@code t}) oppure dato riconosciuto ({@code label} e {@code ph}).
     *
     * @param t testo invariato, solo nei segmenti di testo
     * @param label tipo del dato, solo nei segmenti dei dati
     * @param ph segnaposto numerato del servizio: uguale per lo stesso valore
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Segmento(String t, String label, String ph) {

        Optional<FrammentoDescrizione> frammento() {
            if (label == null) {
                return Optional.ofNullable(t).<FrammentoDescrizione>map(Testo::new);
            }
            if (ph == null || ph.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(new DatoPersonale(CATEGORIE.getOrDefault(label, CategoriaDatoPersonale.ALTRO), ph));
        }

        @Override
        public String toString() {
            return label == null ? "Segmento[testo]" : "Segmento[" + label + "]";
        }
    }
}
