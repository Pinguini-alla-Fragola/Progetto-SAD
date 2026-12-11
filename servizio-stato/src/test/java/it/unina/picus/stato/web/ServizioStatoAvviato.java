package it.unina.picus.stato.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.stato.ServizioStatoApplication;

/**
 * US-295 · Un'istanza del servizio di stato avviata come da riga di comando, con le sole variabili pubbliche
 * documentate ({@code STATO_PICUS_URL}, {@code STATO_RENDICONTAZIONE_URL}, {@code STATO_OSCURATORE_URL},
 * {@code STATO_VALIDITA}, {@code STATO_ARCHIVIO}…) e letta solo via HTTP, come un visitatore. Ogni istanza ha porta
 * e archivi propri: le prove possono girare in parallelo. Il primo ciclo di rilevazione parte all'avvio, quindi
 * nessuna prova attende l'intervallo di un minuto.
 */
final class ServizioStatoAvviato implements AutoCloseable {
    static final Duration ATTESA_MASSIMA = Duration.ofSeconds(20);
    private static final Duration PASSO = Duration.ofMillis(50);

    private final ConfigurableApplicationContext contesto;
    private final URI base;
    private final HttpClient client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
            .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(5)).build();

    private ServizioStatoAvviato(ConfigurableApplicationContext contesto) {
        this.contesto = contesto;
        int porta = contesto.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
        this.base = URI.create("http://127.0.0.1:" + porta);
    }

    /**
     * Avvia il servizio con i tre servizi della storia simulati. La posta resta esclusa ({@code STATO_POSTA_URL}
     * vuoto, il predefinito documentato) e la gestione disattivata.
     */
    static ServizioStatoAvviato avvia(Path cartella, ComponenteFinto picus, ComponenteFinto rendicontazione,
                                      ComponenteFinto oscuratore, Map<String, String> altre) {
        var variabili = new LinkedHashMap<String, String>();
        variabili.put("STATO_PICUS_URL", picus.indirizzo().toString());
        variabili.put("STATO_RENDICONTAZIONE_URL", rendicontazione.indirizzo().toString());
        variabili.put("STATO_OSCURATORE_URL", oscuratore.indirizzo().toString());
        variabili.put("STATO_POSTA_URL", "");
        variabili.put("STATO_GESTIONE_TOKEN", "");
        variabili.put("STATO_ARCHIVIO", cartella.resolve("giorni.json").toString());
        variabili.put("STATO_ARCHIVIO_INCIDENTI", "");
        variabili.put("STATO_ARCHIVIO_MANUTENZIONI", "");
        variabili.putAll(altre);
        List<String> argomenti = new ArrayList<>(List.of("--server.port=0", "--server.address=127.0.0.1",
                "--spring.main.banner-mode=off", "--spring.jmx.enabled=false"));
        variabili.forEach((nome, valore) -> argomenti.add("--" + nome + "=" + valore));
        return new ServizioStatoAvviato(SpringApplication.run(ServizioStatoApplication.class,
                argomenti.toArray(String[]::new)));
    }

    static ServizioStatoAvviato avvia(Path cartella, ComponenteFinto picus, ComponenteFinto rendicontazione,
                                      ComponenteFinto oscuratore) {
        return avvia(cartella, picus, rendicontazione, oscuratore, Map.of());
    }

    URI indirizzo(String percorso) {
        return base.resolve(percorso);
    }

    HttpResponse<String> get(URI indirizzo) {
        return invia(HttpRequest.newBuilder(indirizzo).timeout(Duration.ofSeconds(10)).GET().build());
    }

    /**
     * Richiesta come quelle del team con {@code curl}: metodo, intestazione {@code Authorization} (nessuna se null) e
     * corpo JSON (nessun corpo se null).
     */
    HttpResponse<String> invia(String metodo, String percorso, String autorizzazione, String corpo) {
        var richiesta = HttpRequest.newBuilder(indirizzo(percorso)).timeout(Duration.ofSeconds(10));
        if (autorizzazione != null) richiesta.header("Authorization", autorizzazione);
        if (corpo == null) {
            richiesta.method(metodo, HttpRequest.BodyPublishers.noBody());
        } else {
            richiesta.header("Content-Type", "application/json")
                    .method(metodo, HttpRequest.BodyPublishers.ofString(corpo));
        }
        return invia(richiesta.build());
    }

    private HttpResponse<String> invia(HttpRequest richiesta) {
        try {
            return client.send(richiesta, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new AssertionError("Il servizio di stato non risponde a " + richiesta.uri(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Richiesta interrotta: " + richiesta.uri(), e);
        }
    }

    HttpResponse<String> get(String percorso) {
        return get(indirizzo(percorso));
    }

    /** I dati pubblici di {@code /stato/stato.json}, verificando risposta e tipo. */
    Map<String, Object> stato() {
        var risposta = get("/stato/stato.json");
        assertThat(risposta.statusCode()).as("codice di /stato/stato.json").isEqualTo(200);
        assertThat(risposta.headers().firstValue("Content-Type")).as("tipo di /stato/stato.json")
                .hasValueSatisfying(tipo -> assertThat(tipo).startsWith("application/json"));
        return JsonPath.read(risposta.body(), "$");
    }

    /** Rilegge {@code stato.json} finché la condizione vale, entro {@link #ATTESA_MASSIMA}. */
    Map<String, Object> attendi(String descrizione, Predicate<Map<String, Object>> condizione) {
        Instant limite = Instant.now().plus(ATTESA_MASSIMA);
        Map<String, Object> ultimo = stato();
        while (!condizione.test(ultimo)) {
            if (Instant.now().isAfter(limite)) {
                throw new AssertionError("Entro " + ATTESA_MASSIMA.toSeconds() + " s non si è verificato: "
                        + descrizione + ". Ultimo stato.json: " + ultimo);
            }
            try {
                Thread.sleep(PASSO);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Attesa interrotta", e);
            }
            ultimo = stato();
        }
        return ultimo;
    }

    /** Attende la fine del primo ciclo di rilevazione: da lì {@code ultimaRilevazione} è valorizzata. */
    Map<String, Object> attendiPrimaRilevazione() {
        return attendi("prima rilevazione conclusa", stato -> stato.get("ultimaRilevazione") != null);
    }

    @Override
    public void close() {
        contesto.close();
    }

    // Lettura dei dati pubblici

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> componenti(Map<String, Object> stato) {
        return (List<Map<String, Object>>) stato.get("componenti");
    }

    static Map<String, Object> componente(Map<String, Object> stato, String id) {
        return componenti(stato).stream().filter(c -> id.equals(c.get("id"))).findFirst()
                .orElseThrow(() -> new AssertionError("Componente " + id + " assente da stato.json: " + stato));
    }

    static List<String> id(Map<String, Object> stato) {
        return componenti(stato).stream().map(c -> (String) c.get("id")).toList();
    }

    /** Corpo JSON di una risposta, verificandone il tipo. */
    static Map<String, Object> json(HttpResponse<String> risposta) {
        assertThat(risposta.headers().firstValue("Content-Type")).as("tipo della risposta")
                .hasValueSatisfying(tipo -> assertThat(tipo).startsWith("application/json"));
        return JsonPath.read(risposta.body(), "$");
    }

    /** Byte correnti di un archivio del servizio; vuoto se il file non esiste ancora. */
    static byte[] byteDi(Path archivio) {
        try {
            return Files.exists(archivio) ? Files.readAllBytes(archivio) : new byte[0];
        } catch (IOException e) {
            throw new UncheckedIOException("Archivio " + archivio + " non leggibile dalla prova", e);
        }
    }

    /** Crea le cartelle indicate, se mancano. */
    static void cartelle(Path... percorsi) {
        try {
            for (var percorso : percorsi) Files.createDirectories(percorso);
        } catch (IOException e) {
            throw new UncheckedIOException("Cartelle di prova non create", e);
        }
    }

    static Instant istante(Map<String, Object> oggetto, String campo) {
        Object valore = oggetto.get(campo);
        assertThat(valore).as(campo + " valorizzato").isInstanceOf(String.class);
        return Instant.parse((String) valore);
    }
}
