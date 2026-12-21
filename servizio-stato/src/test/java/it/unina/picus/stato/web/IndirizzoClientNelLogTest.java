package it.unina.picus.stato.web;

import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.OPERATIVO;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** L'indirizzo scritto nel log per un accesso negato alla gestione è quello del client, non quello del proxy. */
@Execution(ExecutionMode.SAME_THREAD)
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Gestione dello stato: indirizzo del client nel log dei tentativi rifiutati")
class IndirizzoClientNelLogTest {

    /** Indirizzo riservato alla documentazione (RFC 5737). */
    private static final String CLIENT = "203.0.113.7";

    @TempDir
    Path cartella;

    @Test
    @DisplayName("Dietro il proxy il log riporta l'indirizzo di X-Forwarded-For")
    void dietroIlProxy(CapturedOutput log) throws Exception {
        assertThat(tentativo(Map.of("STATO_FORWARD_HEADERS", "native"))).isEqualTo(401);

        assertThat(log.getOut()).contains("Gestione: accesso negato POST /gestione/incidenti da " + CLIENT);
    }

    @Test
    @DisplayName("Senza proxy l'intestazione scritta dal client è ignorata")
    void senzaProxy(CapturedOutput log) throws Exception {
        assertThat(tentativo(Map.of())).isEqualTo(401);

        assertThat(log.getOut()).contains("Gestione: accesso negato POST /gestione/incidenti da 127.0.0.1")
                .doesNotContain(CLIENT);
    }

    private int tentativo(Map<String, String> variabili) throws Exception {
        try (var picus = ComponenteFinto.avvia(OPERATIVO);
                var servizio = ServizioStatoAvviato.avvia(cartella, picus, picus, picus, variabili);
                var client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build()) {
            var richiesta = HttpRequest.newBuilder(servizio.indirizzo("/gestione/incidenti"))
                    .header("X-Forwarded-For", CLIENT).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            return client.send(richiesta, HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }
}
