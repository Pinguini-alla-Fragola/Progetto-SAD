package it.unina.picus.richieste.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.interno.dominio.CategoriaDatoPersonale;
import it.unina.picus.richieste.interno.dominio.DescrizioneOscurata;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.DatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.Testo;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * #257: client di RizzoPII contro un servizio HTTP locale che risponde come {@code POST /analyze} e
 * {@code GET /health}.
 */
@Tag("unit")
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Riconoscimento dei dati personali con RizzoPII")
class RiconoscimentoRizzoPiiTest {

    private static final String DESCRIZIONE = "La misura serve a Mario Rossi per il trasporto";
    private static final String RISPOSTA = """
            {"segments":[{"t":"La misura serve a "},
            {"label":"FULLNAME","ph":"[FULLNAME_1]","src":"modello","validated":false},
            {"t":" per il trasporto"}],"anonymized_text":"La misura serve a [FULLNAME_1] per il trasporto",
            "mapping":{},"n_entities":1}""";

    private final JsonMapper json = JsonMapper.builder().build();
    private final AtomicReference<String> ricevuto = new AtomicReference<>();
    private final AtomicReference<Risposta> risposta = new AtomicReference<>(new Risposta(200, RISPOSTA));
    private final AtomicReference<Risposta> salute = new AtomicReference<>(new Risposta(200, "{\"status\":\"ok\"}"));
    /** Libera le risposte lente: il test non aspetta la loro fine, che interessa solo al servizio di prova. */
    private final CountDownLatch rilascio = new CountDownLatch(1);
    private HttpServer server;

    /** Risposta del servizio di prova; senza lunghezza il corpo è inviato a blocchi. */
    private record Risposta(int stato, String corpo, long attesaMillis, boolean senzaLunghezza) {
        Risposta(int stato, String corpo) {
            this(stato, corpo, 0, false);
        }
    }

    @BeforeEach
    void avvia() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/analyze", this::rispondi);
        server.createContext("/health", scambio -> invia(scambio, salute.get()));
        server.start();
    }

    @AfterEach
    void ferma() {
        fermaServer();
    }

    /** Ferma il servizio senza aspettare le risposte lente ancora in corso, che girano sul thread del server. */
    private void fermaServer() {
        rilascio.countDown();
        server.stop(0);
    }

    private void rispondi(HttpExchange scambio) throws IOException {
        ricevuto.set(new String(scambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        invia(scambio, risposta.get());
    }

    private void invia(HttpExchange scambio, Risposta attesa) throws IOException {
        try {
            if (attesa.attesaMillis() > 0) {
                rilascio.await(attesa.attesaMillis(), TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        byte[] corpo = attesa.corpo().getBytes(StandardCharsets.UTF_8);
        scambio.getResponseHeaders().add("Content-Type", "application/json");
        scambio.sendResponseHeaders(attesa.stato(), attesa.senzaLunghezza() ? 0 : corpo.length);
        try (var uscita = scambio.getResponseBody()) {
            uscita.write(corpo);
        }
    }

    private RiconoscimentoRizzoPii client(Duration timeout) {
        URI indirizzo = URI.create("http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort()
                + "/");
        return new RiconoscimentoRizzoPii(indirizzo, timeout);
    }

    private RiconoscimentoRizzoPii client() {
        return client(Duration.ofSeconds(2));
    }

    @Test
    @DisplayName("Converte i segmenti in frammenti con la categoria PICUS e il riferimento del servizio")
    void frammenti() {
        var frammenti = client().scomponi(DESCRIZIONE);

        assertThat(frammenti).containsExactly(new Testo("La misura serve a "),
                new DatoPersonale(CategoriaDatoPersonale.PERSONA, "[FULLNAME_1]"), new Testo(" per il trasporto"));
        assertThat(DescrizioneOscurata.componi(frammenti)).isEqualTo("La misura serve a [Persona 1] per il trasporto");
    }

    @Test
    @DisplayName("Chiede l'analisi senza dizionario e con i tipi di contesto esclusi")
    void corpoDellaRichiesta() {
        client().scomponi(DESCRIZIONE);

        JsonNode corpo = json.readTree(ricevuto.get());
        assertThat(corpo.path("text").asString()).isEqualTo(DESCRIZIONE);
        assertThat(corpo.path("include_mapping").asBoolean(true)).isFalse();
        assertThat(corpo.path("exclude_tags").valueStream().map(JsonNode::asString).toList())
                .containsExactlyElementsOf(RiconoscimentoRizzoPii.TIPI_IN_CHIARO)
                .doesNotContainAnyElementsOf(RiconoscimentoRizzoPii.CATEGORIE.keySet());
    }

    @Test
    @DisplayName("Gli spazi non separabili ai bordi non vanno al servizio, che li toglierebbe, e restano nel testo")
    void spaziAiBordi() {
        var frammenti = client().scomponi(" " + DESCRIZIONE + "  ");

        assertThat(json.readTree(ricevuto.get()).path("text").asString()).isEqualTo(DESCRIZIONE);
        assertThat(frammenti).containsExactly(new Testo(" "), new Testo("La misura serve a "),
                new DatoPersonale(CategoriaDatoPersonale.PERSONA, "[FULLNAME_1]"), new Testo(" per il trasporto"),
                new Testo("  "));
        assertThat(DescrizioneOscurata.componi(frammenti))
                .isEqualTo(" La misura serve a [Persona 1] per il trasporto  ");
    }

    @Test
    @DisplayName("Una descrizione di soli spazi non interroga il servizio")
    void soloSpazi() {
        assertThat(client().scomponi("  ")).containsExactly(new Testo("  "));
        assertThat(ricevuto.get()).isNull();
    }

    @Test
    @DisplayName("Ogni tipo sostituito ha la sua categoria; un tipo nuovo diventa Dato personale")
    void categorie() {
        risposta.set(new Risposta(200, """
                {"segments":[{"label":"CF","ph":"[CF_1]"},{"t":" e "},{"label":"NUOVO","ph":"[NUOVO_1]"}]}"""));

        var frammenti = client().scomponi("RSSMRA85H12F205Y e valore");

        assertThat(frammenti).containsExactly(new DatoPersonale(CategoriaDatoPersonale.CODICE_FISCALE, "[CF_1]"),
                new Testo(" e "), new DatoPersonale(CategoriaDatoPersonale.ALTRO, "[NUOVO_1]"));
    }

    @Test
    @DisplayName("Timeout: invio rifiutato, nel log il motivo e mai la descrizione")
    void timeout(CapturedOutput log) {
        risposta.set(new Risposta(200, RISPOSTA, 1_500, false));

        assertThatThrownBy(() -> client(Duration.ofMillis(300)).scomponi(DESCRIZIONE))
                .isInstanceOf(OscuramentoNonDisponibileException.class)
                .hasMessageNotContaining("Mario");
        assertThat(log.getAll()).contains("nessuna risposta entro 300 ms").doesNotContain("Mario", "trasporto");
    }

    @Test
    @DisplayName("Servizio spento: invio rifiutato")
    void spento(CapturedOutput log) {
        var client = client();
        fermaServer();

        assertThatThrownBy(() -> client.scomponi(DESCRIZIONE)).isInstanceOf(OscuramentoNonDisponibileException.class);
        assertThat(log.getAll()).contains("servizio non raggiungibile").doesNotContain("Mario");
    }

    @Test
    @DisplayName("Errore del servizio, corpo illeggibile o null, senza segmenti o senza lunghezza: invio rifiutato")
    void risposteNonValide(CapturedOutput log) {
        for (Risposta nonValida : List.of(new Risposta(503, "{\"error\":\"loading\"}"),
                new Risposta(200, "Mario Rossi non è JSON"),
                new Risposta(200, "null"),
                new Risposta(200, "{\"segments\":[]}"),
                new Risposta(200, "{\"segments\":[{\"label\":\"FULLNAME\"}]}"),
                new Risposta(200, "{\"segments\":[null]}"),
                new Risposta(200, RISPOSTA, 0, true))) {
            risposta.set(nonValida);
            assertThatThrownBy(() -> client().scomponi(DESCRIZIONE))
                    .as("risposta %s", nonValida)
                    .isInstanceOf(OscuramentoNonDisponibileException.class);
        }
        assertThat(log.getAll()).doesNotContain("Mario", "trasporto");
    }

    @Test
    @DisplayName("Una risposta che non conserva il testo inviato è rifiutata")
    void incoerente(CapturedOutput log) {
        risposta.set(new Risposta(200, """
                {"segments":[{"t":"Testo inventato "},{"label":"FULLNAME","ph":"[FULLNAME_1]"}]}"""));

        assertThatThrownBy(() -> client().scomponi(DESCRIZIONE)).isInstanceOf(OscuramentoNonDisponibileException.class);
        assertThat(log.getAll()).contains("risposta incoerente con il testo inviato").doesNotContain("inventato");
    }

    @Test
    @DisplayName("Il servizio è disponibile quando /health risponde 200, cioè a modello caricato")
    void disponibile(CapturedOutput log) {
        assertThat(client().disponibile()).isTrue();
        assertThat(ricevuto.get()).isNull();
        assertThat(log.getAll()).doesNotContain("Servizio di oscuramento");
    }

    @Test
    @DisplayName("Modello in caricamento, servizio lento o spento: non disponibile, con il motivo nel log")
    void nonDisponibile(CapturedOutput log) {
        salute.set(new Risposta(503, "{\"status\":\"loading\"}"));
        assertThat(client().disponibile()).isFalse();
        assertThat(log.getAll()).contains("non disponibile: risposta HTTP 503");

        salute.set(new Risposta(200, "{}", 1_500, false));
        assertThat(client(Duration.ofMillis(300)).disponibile()).isFalse();
        assertThat(log.getAll()).contains("non disponibile: nessuna risposta entro 300 ms");

        var spento = client();
        fermaServer();
        assertThat(spento.disponibile()).isFalse();
        assertThat(log.getAll()).contains("non disponibile: servizio non raggiungibile");
    }

    @Test
    @DisplayName("Senza indirizzo il servizio non è disponibile e nessuna descrizione passa, salvo i soli formati")
    void senzaIndirizzo(CapturedOutput log) {
        var configurazione = new ConfigurazioneOscuramento();
        var nonConfigurato = configurazione.riconoscimentoDatiPersonali(" ", Duration.ofSeconds(2), false);

        assertThat(nonConfigurato.disponibile()).isFalse();
        assertThatThrownBy(() -> nonConfigurato.scomponi(DESCRIZIONE))
                .isInstanceOf(OscuramentoNonDisponibileException.class);
        assertThat(log.getAll()).contains("le descrizioni delle richieste non sono compilabili");

        var soloFormati = configurazione.riconoscimentoDatiPersonali("", Duration.ofSeconds(2), true);
        assertThat(soloFormati.disponibile()).isTrue();
        assertThat(soloFormati.scomponi(DESCRIZIONE)).containsExactly(new Testo(DESCRIZIONE));
        assertThat(log.getAll()).contains("PICUS_OSCURAMENTO_SOLO_FORMATI attivo").doesNotContain("Mario");
    }
}
