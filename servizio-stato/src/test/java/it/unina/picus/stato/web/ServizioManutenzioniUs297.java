package it.unina.picus.stato.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

import com.jayway.jsonpath.JsonPath;

/**
 * #309 · Servizio di stato avviato con la gestione delle manutenzioni (#307), usato dall'esterno come farebbe il team
 * con curl: scritture su /gestione/manutenzioni con l'intestazione Authorization scelta dalla prova e letture
 * pubbliche di /stato/stato.json. Riusa ServizioStatoAvviato per composizione e imposta solo le variabili documentate
 * STATO_GESTIONE_TOKEN e STATO_ARCHIVIO_MANUTENZIONI. L'archivio delle manutenzioni sta in una cartella propria,
 * distinta da quella dello storico giornaliero. Le date si inviano come istanti ISO 8601 con l'offset italiano
 * (in dicembre +01:00), come nell'esempio della documentazione.
 */
final class ServizioManutenzioniUs297 implements AutoCloseable {
    /** Token sintetico di prova: 48 caratteri, oltre il minimo documentato di 32. */
    static final String TOKEN = "us297-token-sintetico-di-prova-abcdefghij0123456";
    static final String BEARER = "Bearer " + TOKEN;
    static final String PERCORSO = "/gestione/manutenzioni";
    static final ZoneId ROMA = ZoneId.of("Europe/Rome");
    private static final DateTimeFormatter CON_OFFSET = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final ServizioStatoAvviato servizio;
    private final Path archivioManutenzioni;
    private final HttpClient client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
        .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(5)).build();

    private ServizioManutenzioniUs297(ServizioStatoAvviato servizio, Path archivioManutenzioni) {
        this.servizio = servizio;
        this.archivioManutenzioni = archivioManutenzioni;
    }

    /**
     * Avvia il servizio con il token indicato ({@code ""} disattiva la gestione). Lo storico va in cartellaStorico,
     * le manutenzioni nel file archivioManutenzioni.
     */
    static ServizioManutenzioniUs297 avvia(Path cartellaStorico, Path archivioManutenzioni, String token,
                                           ComponenteFinto picus, ComponenteFinto rendicontazione,
                                           ComponenteFinto oscuratore) {
        try {
            Files.createDirectories(cartellaStorico);
            Files.createDirectories(archivioManutenzioni.getParent());
        } catch (IOException e) {
            throw new UncheckedIOException("Cartelle di prova non create", e);
        }
        var servizio = ServizioStatoAvviato.avvia(cartellaStorico, picus, rendicontazione, oscuratore, Map.of(
            "STATO_GESTIONE_TOKEN", token,
            "STATO_ARCHIVIO_MANUTENZIONI", archivioManutenzioni.toString()));
        return new ServizioManutenzioniUs297(servizio, archivioManutenzioni);
    }

    // Scritture del team

    /** POST con corpo JSON (o senza corpo se null) e l'intestazione Authorization indicata, o nessuna. */
    HttpResponse<String> post(String percorso, String autorizzazione, String corpo) {
        return invia("POST", percorso, autorizzazione, corpo);
    }

    /** PUT con corpo JSON e l'intestazione Authorization indicata, o nessuna. */
    HttpResponse<String> put(String percorso, String autorizzazione, String corpo) {
        return invia("PUT", percorso, autorizzazione, corpo);
    }

    /** Pubblica una manutenzione con il token del team, verifica il 201 e restituisce la manutenzione della risposta. */
    Map<String, Object> pubblica(String titolo, String motivo, List<String> componenti, Instant inizio, Instant fine) {
        var risposta = post(PERCORSO, BEARER, corpo(titolo, motivo, componenti, inizio, fine));
        assertThat(risposta.statusCode()).as("pubblicazione con il token del team: " + risposta.body()).isEqualTo(201);
        return json(risposta);
    }

    /** Chiude una manutenzione con il token del team e verifica il 200. */
    Map<String, Object> chiudi(String id, String testo) {
        var risposta = post(percorsoChiusura(id), BEARER, testo == null ? null : corpoTesto(testo));
        assertThat(risposta.statusCode()).as("chiusura con il token del team: " + risposta.body()).isEqualTo(200);
        return json(risposta);
    }

    static String percorsoManutenzione(String id) {
        return PERCORSO + "/" + id;
    }

    static String percorsoAggiornamenti(String id) {
        return percorsoManutenzione(id) + "/aggiornamenti";
    }

    static String percorsoChiusura(String id) {
        return percorsoManutenzione(id) + "/chiusura";
    }

    /** Istante in ora italiana con l'offset, troncato al secondo: per esempio 2026-12-10T22:00:00+01:00. */
    static String italiano(Instant istante) {
        return istante.truncatedTo(ChronoUnit.SECONDS).atZone(ROMA).toOffsetDateTime().format(CON_OFFSET);
    }

    /** Istante attuale troncato al secondo, come lo invia la prova. */
    static Instant adesso() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS);
    }

    /** Corpo documentato per pubblicazione e modifica. I testi di prova sono sintetici e senza virgolette. */
    static String corpo(String titolo, String motivo, List<String> componenti, Instant inizio, Instant fine) {
        return corpoGrezzo(titolo, motivo, componenti, "\"" + italiano(inizio) + "\"", "\"" + italiano(fine) + "\"");
    }

    /** Corpo con inizio e fine già scritti come valori JSON: per provare date senza offset o numeriche. */
    static String corpoGrezzo(String titolo, String motivo, List<String> componenti, String inizioJson,
                              String fineJson) {
        var elenco = String.join(",", componenti.stream().map(c -> "\"" + c + "\"").toList());
        return "{\"titolo\":\"" + titolo + "\",\"motivo\":\"" + motivo + "\",\"componenti\":[" + elenco + "],"
            + "\"inizio\":" + inizioJson + ",\"fine\":" + fineJson + "}";
    }

    /** Corpo documentato per aggiornamenti e chiusura. */
    static String corpoTesto(String testo) {
        return "{\"testo\":\"" + testo + "\"}";
    }

    // Letture pubbliche

    /** I dati pubblici correnti di stato.json. */
    Map<String, Object> stato() {
        return servizio.stato();
    }

    /** Rilegge stato.json finché la condizione vale, entro il limite di ServizioStatoAvviato. */
    Map<String, Object> attendi(String descrizione, Predicate<Map<String, Object>> condizione) {
        return servizio.attendi(descrizione, condizione);
    }

    /** Attende la fine del primo ciclo di rilevazione: da lì i componenti hanno uno stato rilevato. */
    Map<String, Object> attendiPrimaRilevazione() {
        return servizio.attendiPrimaRilevazione();
    }

    /** La manutenzione con questo id in stato.json, se pubblicata: il confronto non dipende dalle altre. */
    Optional<Map<String, Object>> manutenzionePubblica(String id) {
        return manutenzioneIn(stato(), id);
    }

    static Optional<Map<String, Object>> manutenzioneIn(Map<String, Object> stato, String id) {
        return manutenzioni(stato).stream().filter(m -> id.equals(m.get("id"))).findFirst();
    }

    /** Manutenzioni di stato.json con questo titolo: per verificare che un tentativo non ne abbia creata una. */
    List<Map<String, Object>> manutenzioniConTitolo(String titolo) {
        return manutenzioni(stato()).stream().filter(m -> titolo.equals(m.get("titolo"))).toList();
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> manutenzioni(Map<String, Object> stato) {
        return (List<Map<String, Object>>) stato.get("manutenzioni");
    }

    /** Stato pubblicato di un componente in stato.json. */
    static String statoComponente(Map<String, Object> stato, String id) {
        return (String) ServizioStatoAvviato.componente(stato, id).get("stato");
    }

    /** Byte correnti del file delle manutenzioni; vuoto se il file non esiste ancora. */
    byte[] archivio() {
        try {
            return Files.exists(archivioManutenzioni) ? Files.readAllBytes(archivioManutenzioni) : new byte[0];
        } catch (IOException e) {
            throw new UncheckedIOException("Archivio delle manutenzioni non leggibile dalla prova", e);
        }
    }

    static Map<String, Object> json(HttpResponse<String> risposta) {
        assertThat(risposta.headers().firstValue("Content-Type")).as("tipo della risposta")
            .hasValueSatisfying(tipo -> assertThat(tipo).startsWith("application/json"));
        return JsonPath.read(risposta.body(), "$");
    }

    static Instant istante(Map<String, Object> oggetto, String campo) {
        return ServizioStatoAvviato.istante(oggetto, campo);
    }

    private HttpResponse<String> invia(String metodo, String percorso, String autorizzazione, String corpo) {
        var richiesta = HttpRequest.newBuilder(servizio.indirizzo(percorso)).timeout(Duration.ofSeconds(10));
        if (autorizzazione != null) richiesta.header("Authorization", autorizzazione);
        if (corpo != null) {
            richiesta.header("Content-Type", "application/json")
                .method(metodo, HttpRequest.BodyPublishers.ofString(corpo));
        } else {
            richiesta.method(metodo, HttpRequest.BodyPublishers.noBody());
        }
        var costruita = richiesta.build();
        try {
            return client.send(costruita, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new AssertionError("Il servizio di stato non risponde a " + costruita.uri(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Richiesta interrotta: " + costruita.uri(), e);
        }
    }

    @Override
    public void close() {
        servizio.close();
    }
}
