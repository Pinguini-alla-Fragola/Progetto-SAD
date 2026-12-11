package it.unina.picus.stato.web;

import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.OPERATIVO;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.jayway.jsonpath.JsonPath;

/**
 * BUG-111 e SEC-115 attraverso l'HTTP, come il team con {@code curl}: due modifiche di una manutenzione partite dalla
 * stessa versione danno {@code 200} e poi {@code 409}; un token sbagliato lascia una riga nel log, senza il token.
 */
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Gestione: modifiche concorrenti delle manutenzioni e accessi negati nel log")
class ModificaManutenzioniConcorrentiTest {
    private static final String TOKEN = "token-sintetico-di-prova-manutenzioni-0123456789";
    private static final HttpClient CLIENT = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();

    @TempDir
    static Path cartella;

    private static ComponenteFinto picus;
    private static ComponenteFinto rendicontazione;
    private static ComponenteFinto oscuratore;
    private static ServizioStatoAvviato servizio;

    @BeforeAll
    static void avvia() {
        picus = ComponenteFinto.avvia(OPERATIVO);
        rendicontazione = ComponenteFinto.avvia(OPERATIVO);
        oscuratore = ComponenteFinto.avvia(OPERATIVO);
        servizio = ServizioStatoAvviato.avvia(cartella, picus, rendicontazione, oscuratore,
                Map.of("STATO_GESTIONE_TOKEN", TOKEN));
    }

    @AfterAll
    static void ferma() {
        servizio.close();
        picus.close();
        rendicontazione.close();
        oscuratore.close();
    }

    private static HttpResponse<String> invia(String metodo, String percorso, String autorizzazione, String corpo)
            throws IOException, InterruptedException {
        var richiesta = HttpRequest.newBuilder(servizio.indirizzo(percorso)).timeout(Duration.ofSeconds(10))
                .header("Authorization", autorizzazione).header("Content-Type", "application/json")
                .method(metodo, HttpRequest.BodyPublishers.ofString(corpo)).build();
        return CLIENT.send(richiesta, HttpResponse.BodyHandlers.ofString());
    }

    private static String corpo(String componenti, String fine, String precedente) {
        return """
                {"titolo":"Aggiornamento","motivo":"Nuova versione","componenti":%s,
                 "inizio":"%s","fine":"%s"%s}""".formatted(componenti, INIZIO, fine,
                precedente == null ? "" : ",\"precedente\":" + precedente);
    }

    private static final Instant INIZIO = Instant.now().plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.MINUTES);
    private static final Instant FINE = INIZIO.plus(Duration.ofHours(2));

    @Test
    @DisplayName("Due PUT con la stessa versione letta: 200 e poi 409, e resta la prima modifica")
    void secondaModificaRifiutata() throws Exception {
        var pubblicata = invia("POST", "/gestione/manutenzioni", "Bearer " + TOKEN,
                corpo("[\"picus\"]", FINE.toString(), null));
        assertThat(pubblicata.statusCode()).isEqualTo(201);
        String id = JsonPath.read(pubblicata.body(), "$.id");
        String letta = """
                {"titolo":"Aggiornamento","motivo":"Nuova versione","componenti":["picus"],"inizio":"%s","fine":"%s"}"""
                .formatted(INIZIO, FINE);

        var prima = invia("PUT", "/gestione/manutenzioni/" + id, "Bearer " + TOKEN,
                corpo("[\"picus\",\"oscuratore\"]", FINE.toString(), letta));
        var seconda = invia("PUT", "/gestione/manutenzioni/" + id, "Bearer " + TOKEN,
                corpo("[\"picus\"]", FINE.plus(Duration.ofHours(1)).toString(), letta));

        assertThat(prima.statusCode()).isEqualTo(200);
        assertThat(seconda.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(seconda.body(), "$.errore")).contains("cambiata nel frattempo");
        assertThat(servizio.stato().toString()).contains("oscuratore");
    }

    @Test
    @DisplayName("Un PUT senza versione letta si comporta come prima")
    void senzaPrecedente() throws Exception {
        var pubblicata = invia("POST", "/gestione/manutenzioni", "Bearer " + TOKEN,
                corpo("[\"picus\"]", FINE.toString(), null));
        String id = JsonPath.read(pubblicata.body(), "$.id");

        assertThat(invia("PUT", "/gestione/manutenzioni/" + id, "Bearer " + TOKEN,
                corpo("[\"oscuratore\"]", FINE.toString(), null)).statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("Un token sbagliato riceve 401 e lascia nel log metodo e percorso, mai il token")
    void accessoNegatoNelLog(CapturedOutput log) throws Exception {
        String sbagliato = new StringBuilder(TOKEN).reverse().toString();
        var risposta = invia("POST", "/gestione/incidenti", "Bearer " + sbagliato, "{}");

        assertThat(risposta.statusCode()).isEqualTo(401);
        assertThat(log.getOut()).contains("Gestione: accesso negato POST /gestione/incidenti da ")
                .doesNotContain(sbagliato).doesNotContain(TOKEN);
    }
}
