package it.unina.picus.rendicontazioneremota.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

@Tag("unit")
@DisplayName("Inoltro al servizio della rendicontazione: intestazioni, tempi e interruttore automatico")
class InoltroRendicontazioneTest {

    private static final IdentitaAutenticata OPERATORE =
            new IdentitaAutenticata(UUID.fromString("00000000-0000-0000-0000-0000000000a1"), RuoloUtente.OPERATORE);
    private static final ImpostazioniRendicontazione IMPOSTAZIONI = new ImpostazioniRendicontazione(true,
            "http://rendicontazione:8081/", false, Duration.ofSeconds(1), Duration.ofSeconds(5),
            Duration.ofSeconds(60));

    private final ServizioFinto servizio = new ServizioFinto();
    private final InoltroRendicontazione inoltro = new InoltroRendicontazione(servizio,
            (account, ruolo) -> "token-" + account + "-" + ruolo, IMPOSTAZIONI);

    @Test
    @DisplayName("Al servizio non arrivano cookie, credenziali, token CSRF né intestazioni interne; arrivano il token "
            + "interno, la traccia e l'identificativo della richiesta")
    void intestazioniVersoIlServizio() {
        servizio.risposte.add(risposta(200, Map.of("Content-Type", List.of("application/json"))));

        inoltro.inoltra(OPERATORE, richiesta("GET", "/api/monitoraggio/schede/modulo", Map.of(
                "Cookie", List.of("JSESSIONID=abc"), "Authorization", List.of("Basic eDp5"),
                "X-Picus-Prova", List.of("interna"), "X-XSRF-TOKEN", List.of("csrf"),
                "Accept", List.of("application/json"), "X-Request-Id", List.of("richiesta-42"))));

        Map<String, List<String>> inviate = servizio.ricevute.getFirst().intestazioni();
        assertThat(inviate).doesNotContainKeys("Cookie", "X-Picus-Prova", "X-XSRF-TOKEN")
                .containsEntry("Accept", List.of("application/json"))
                .containsEntry("Authorization", List.of("Bearer token-" + OPERATORE.accountId() + "-OPERATORE"))
                .containsEntry("X-Request-Id", List.of("richiesta-42"));
        assertThat(inviate.get("traceparent").getFirst()).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01");
    }

    @Test
    @DisplayName("Al browser arrivano solo le intestazioni del contenuto: niente cookie del servizio")
    void intestazioniVersoIlBrowser() {
        servizio.risposte.add(risposta(201, Map.of("Content-Type", List.of("application/json"),
                "Location", List.of("/api/monitoraggio/schede/1"), "Set-Cookie", List.of("SERVIZIO=1"),
                "X-Frame-Options", List.of("SAMEORIGIN"))));

        RispostaInoltrata risposta = inoltro.inoltra(OPERATORE, richiesta("POST", "/api/monitoraggio/schede", Map.of()));

        assertThat(risposta.stato()).isEqualTo(201);
        assertThat(risposta.intestazioni()).containsOnlyKeys("Content-Type", "Location");
    }

    @Test
    @DisplayName("Il 401 JSON del servizio diventa il 401 di PICUS, a corpo vuoto e senza intestazioni")
    void tokenRifiutato() throws Exception {
        servizio.risposte.add(new RispostaInoltrata(401, Map.of("Content-Type", List.of("application/json"),
                "WWW-Authenticate", List.of("Bearer error=\"invalid_token\"")),
                new ByteArrayInputStream("{\"codice\":\"NON_AUTENTICATO\"}".getBytes(StandardCharsets.UTF_8))));

        RispostaInoltrata risposta = inoltro.inoltra(OPERATORE, richiesta("GET", "/api/monitoraggio/schede/modulo",
                Map.of()));

        assertThat(risposta.stato()).isEqualTo(401);
        assertThat(risposta.intestazioni()).isEmpty();
        assertThat(risposta.corpo().readAllBytes()).isEmpty();
        assertThat(inoltro.statoInterruttore()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("Un Location assoluto del servizio diventa un percorso di PICUS")
    void locationAssoluto() {
        servizio.risposte.add(risposta(201,
                Map.of("Location", List.of("http://rendicontazione:8081/api/monitoraggio/schede/1"))));

        RispostaInoltrata risposta = inoltro.inoltra(OPERATORE, richiesta("POST", "/api/monitoraggio/schede", Map.of()));

        assertThat(risposta.intestazioni()).containsEntry("Location", List.of("/api/monitoraggio/schede/1"));
    }

    @Test
    @DisplayName("Una traccia ricevuta continua con un nuovo passaggio; una non valida ne apre una nuova")
    void traccia() {
        String ricevuta = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

        assertThat(InoltroRendicontazione.traccia(ricevuta))
                .startsWith("00-0af7651916cd43dd8448eb211c80319c-").isNotEqualTo(ricevuta);
        assertThat(InoltroRendicontazione.traccia("00-" + "0".repeat(32) + "-b7ad6b7169203331-01"))
                .doesNotContain("0".repeat(32));
        assertThat(InoltroRendicontazione.traccia("non valida")).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01");
        assertThat(InoltroRendicontazione.idRichiesta("a b\nc")).matches("[0-9a-f-]{36}");
    }

    @Test
    @DisplayName("Le esportazioni attendono fino a 60 secondi per lettura, le API in JSON 5")
    void tempiPerPercorso() {
        for (int i = 0; i < 3; i++) {
            servizio.risposte.add(risposta(200, Map.of()));
        }
        inoltro.inoltra(OPERATORE, richiesta("GET", "/api/monitoraggio/trimestri/2026/2/schede.zip", Map.of()));
        inoltro.inoltra(OPERATORE, richiesta("GET", "/api/monitoraggio/schede/" + UUID.randomUUID() + "/excel", Map.of()));
        inoltro.inoltra(OPERATORE, richiesta("GET", "/api/monitoraggio/trimestri/2026/2", Map.of()));

        assertThat(servizio.attese).containsExactly(Duration.ofSeconds(60), Duration.ofSeconds(60),
                Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("Con metà delle ultime 20 chiamate fallite l'interruttore si apre e le richieste non partono più")
    void interruttoreSiApre() {
        for (int i = 0; i < 10; i++) {
            servizio.risposte.add(risposta(200, Map.of()));
            servizio.risposte.add(new SocketTimeoutException("Read timed out"));
        }
        for (int i = 0; i < 20; i++) {
            try {
                inoltro.inoltra(OPERATORE, richiesta("GET", "/api/monitoraggio/trimestri/2026/2", Map.of()));
            } catch (RendicontazioneNonDisponibileException atteso) {
                // metà delle chiamate scade
            }
        }
        assertThat(inoltro.statoInterruttore()).isEqualTo(CircuitBreaker.State.OPEN);
        int chiamate = servizio.ricevute.size();

        assertThatThrownBy(() -> inoltro.inoltra(OPERATORE,
                richiesta("GET", "/api/monitoraggio/trimestri/2026/2", Map.of())))
                .isInstanceOf(RendicontazioneNonDisponibileException.class);
        assertThat(servizio.ricevute).hasSize(chiamate);

        inoltro.richiudiInterruttore();
        assertThat(inoltro.statoInterruttore()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("Un 503 del servizio arriva al browser e non conta come guasto; un 500 sì")
    void risposteDiErrore() {
        for (int i = 0; i < 20; i++) {
            servizio.risposte.add(risposta(503, Map.of("Retry-After", List.of("10"))));
        }
        for (int i = 0; i < 20; i++) {
            assertThat(inoltro.inoltra(OPERATORE,
                    richiesta("GET", "/api/monitoraggio/trimestri/2026/2/totali.xlsx", Map.of())).stato())
                    .isEqualTo(503);
        }
        assertThat(inoltro.statoInterruttore()).isEqualTo(CircuitBreaker.State.CLOSED);

        // dieci 500 dopo i 503: metà delle ultime 20 chiamate è fallita
        for (int i = 0; i < 10; i++) {
            servizio.risposte.add(risposta(500, Map.of()));
            assertThat(inoltro.inoltra(OPERATORE,
                    richiesta("GET", "/api/monitoraggio/trimestri/2026/2", Map.of())).stato()).isEqualTo(500);
        }
        assertThat(inoltro.statoInterruttore()).isEqualTo(CircuitBreaker.State.OPEN);
    }

    private static RichiestaInoltrata richiesta(String metodo, String percorso, Map<String, List<String>> intestazioni) {
        return new RichiestaInoltrata(metodo, percorso, null, intestazioni, null, -1);
    }

    private static RispostaInoltrata risposta(int stato, Map<String, List<String>> intestazioni) {
        return new RispostaInoltrata(stato, intestazioni, new ByteArrayInputStream(new byte[0]));
    }

    /** Servizio che restituisce, in ordine, le risposte o gli errori preparati e annota le richieste. */
    private static final class ServizioFinto implements ServizioRendicontazione {

        private final List<Object> risposte = new ArrayList<>();
        private final List<RichiestaInoltrata> ricevute = new ArrayList<>();
        private final List<Duration> attese = new ArrayList<>();

        @Override
        public RispostaInoltrata invia(RichiestaInoltrata richiesta, Duration attesaLettura) throws IOException {
            ricevute.add(richiesta);
            attese.add(attesaLettura);
            Object prossima = risposte.removeFirst();
            if (prossima instanceof IOException errore) {
                throw errore;
            }
            return (RispostaInoltrata) prossima;
        }

        @Override
        public boolean pronto() {
            return true;
        }
    }
}
