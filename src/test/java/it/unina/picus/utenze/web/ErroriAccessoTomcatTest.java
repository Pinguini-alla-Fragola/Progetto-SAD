package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

import it.unina.picus.shared.IntegrazioneTomcat;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Le API di attivazione e recupero, su Tomcat reale, rispondono agli errori nel formato comune {@code codice},
 * {@code messaggio}, {@code campi}: anche per un corpo JSON illeggibile e per il {@code 429} del limite per IP.
 * Le pagine restano HTML e il login JSON conserva il suo {@code errore}.
 *
 * <p>Il limite per IP vale qui due richieste ogni 5 minuti e l'indirizzo del client è letto da
 * {@code X-Forwarded-For}: ogni prova usa un indirizzo suo, così le prove non consumano la soglia l'una
 * dell'altra. Le proprietà sono le stesse di {@link IndirizzoDelClienteTomcatTest}, con cui la classe condivide il
 * contesto: il limite di una verifica del link di recupero per indirizzo non tocca queste prove, che inviano un JSON
 * illeggibile respinto prima del controllo del link.</p>
 */
@DisplayName("Formato degli errori su attivazione, recupero e limite per IP (Tomcat reale)")
@IntegrazioneTomcat
@TestPropertySource(properties = {
        "PICUS_FORWARD_HEADERS=native",
        "picus.utenze.ingressi.max-richieste=2",
        "picus.utenze.recupero.link.max-richieste=1"
})
class ErroriAccessoTomcatTest {

    private static final String FORMATO_NON_VALIDO = "Formato dei dati non valido";
    private static final AtomicInteger INDIRIZZI = new AtomicInteger(1);

    @LocalServerPort
    private int porta;
    @Autowired
    private JsonMapper json;

    private HttpClient client;
    private JsonNode csrf;
    private String indirizzo;

    @BeforeEach
    void apriSessione() throws Exception {
        client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .cookieHandler(new CookieManager()).build();
        var risposta = client.send(richiesta("/api/auth/csrf").GET().build(), HttpResponse.BodyHandlers.ofString());
        csrf = json.readTree(risposta.body());
        indirizzo = "198.51.100." + INDIRIZZI.getAndIncrement();
    }

    @ParameterizedTest(name = "POST {0}")
    @ValueSource(strings = {
            "/api/auth/attiva/verifica",
            "/api/auth/attiva/conferma",
            "/api/auth/attiva/reinvio",
            "/api/auth/recupera",
            "/api/auth/recupera/verifica",
            "/api/auth/recupera/conferma"
    })
    @DisplayName("Un JSON illeggibile risponde 400 nel formato comune, senza i dati ricevuti")
    void jsonIlleggibile(String percorso) throws Exception {
        var risposta = post(percorso, "{\"token\": \"segreto-non-chiuso");

        assertThat(risposta.statusCode()).isEqualTo(400);
        assertThat(risposta.headers().firstValue("Content-Type")).hasValueSatisfying(
                tipo -> assertThat(tipo).startsWith("application/json"));
        assertThat(risposta.body()).doesNotContain("segreto");
        assertFormatoComune(risposta, "BAD_REQUEST", FORMATO_NON_VALIDO);
    }

    @ParameterizedTest(name = "POST {0}")
    @ValueSource(strings = {"/api/auth/attiva/conferma", "/api/auth/recupera/conferma"})
    @DisplayName("Oltre la soglia per IP la risposta 429 è nel formato comune, con Retry-After")
    void oltreLaSoglia(String percorso) throws Exception {
        assertThat(post(percorso, "{").statusCode()).isEqualTo(400);
        assertThat(post(percorso, "{").statusCode()).isEqualTo(400);

        var risposta = post(percorso, "{");

        assertThat(risposta.statusCode()).isEqualTo(429);
        assertThat(risposta.headers().firstValue("Retry-After")).hasValue("300");
        assertFormatoComune(risposta, "TOO_MANY_REQUESTS", LimitatoreIngressiFilter.MESSAGGIO_TROPPE_RICHIESTE);
    }

    @Test
    @DisplayName("Il login JSON con credenziali errate conserva il corpo con il solo errore")
    void loginConservaIlSuoContratto() throws Exception {
        var risposta = post("/api/auth/login",
                "{\"email\":\"nessuno@picus.test\",\"password\":\"Password-sbagliata-1\"}");

        assertThat(risposta.statusCode()).isEqualTo(401);
        assertThat(json.readTree(risposta.body()).propertyNames()).containsExactly("errore");
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/attiva", "/recupera"})
    @DisplayName("Le pagine di attivazione e recupero restano pagine HTML")
    void pagineHtml(String percorso) throws Exception {
        var risposta = client.send(richiesta(percorso).GET().build(), HttpResponse.BodyHandlers.ofString());

        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(risposta.headers().firstValue("Content-Type")).hasValueSatisfying(
                tipo -> assertThat(tipo).startsWith("text/html"));
        assertThat(risposta.body()).contains("<html");
    }

    private void assertFormatoComune(HttpResponse<String> risposta, String codice, String messaggio) {
        JsonNode corpo = json.readTree(risposta.body());
        assertThat(corpo.propertyNames()).containsExactlyInAnyOrder("codice", "messaggio", "campi");
        assertThat(corpo.get("codice").asString()).isEqualTo(codice);
        assertThat(corpo.get("messaggio").asString()).isEqualTo(messaggio);
        assertThat(corpo.get("campi").isEmpty()).isTrue();
    }

    private HttpResponse<String> post(String percorso, String corpo) throws Exception {
        var richiesta = richiesta(percorso)
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", indirizzo)
                .header(csrf.get("headerName").asString(), csrf.get("token").asString())
                .POST(HttpRequest.BodyPublishers.ofString(corpo))
                .build();
        return client.send(richiesta, HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder richiesta(String percorso) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + porta + percorso));
    }
}
