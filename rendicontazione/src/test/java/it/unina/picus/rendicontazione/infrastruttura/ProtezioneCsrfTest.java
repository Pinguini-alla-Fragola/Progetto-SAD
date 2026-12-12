package it.unina.picus.rendicontazione.infrastruttura;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

import it.unina.picus.rendicontazione.ProvaConServizio;

/**
 * Protezione CSRF predefinita: sono esenti solo le richieste con un Bearer (il browser non lo aggiunge da sé), che
 * non aprono sessioni; un cookie, da solo o senza credenziali, non autorizza né letture né scritture.
 */
@DisplayName("Servizio di rendicontazione: protezione CSRF predefinita")
class ProtezioneCsrfTest extends ProvaConServizio {

    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static final String PERCORSO = "/api/prova/identita";
    private static final String COOKIE = "JSESSIONID=sessione-altrui";

    @LocalServerPort
    private int porta;

    @Test
    @DisplayName("letture e scritture con Bearer valido passano senza aprire sessioni né impostare cookie")
    void conBearer() throws Exception {
        String token = PICUS.token(UUID.randomUUID(), "BANCO");

        HttpResponse<String> lettura = invia(richiesta().GET().header("Authorization", "Bearer " + token));
        HttpResponse<String> scrittura = invia(richiesta().POST(HttpRequest.BodyPublishers.noBody())
            .header("Authorization", "Bearer " + token).header("Cookie", COOKIE));

        assertThat(lettura.statusCode()).isEqualTo(200);
        assertThat(scrittura.statusCode()).isEqualTo(200);
        assertThat(lettura.headers().allValues("Set-Cookie")).isEmpty();
        assertThat(scrittura.headers().allValues("Set-Cookie")).isEmpty();
    }

    @Test
    @DisplayName("una scrittura con il solo cookie riceve 403 JSON dal controllo CSRF")
    void scritturaConSoloCookie() throws Exception {
        HttpResponse<String> risposta = invia(richiesta().POST(HttpRequest.BodyPublishers.noBody())
            .header("Cookie", COOKIE));

        assertThat(risposta.statusCode()).isEqualTo(403);
        assertThat(risposta.body()).contains("\"codice\":\"FORBIDDEN\"");
    }

    @Test
    @DisplayName("senza Bearer nessuna scrittura passa e la lettura con il solo cookie riceve 401")
    void senzaBearer() throws Exception {
        HttpResponse<String> scrittura = invia(richiesta().POST(HttpRequest.BodyPublishers.noBody()));
        HttpResponse<String> lettura = invia(richiesta().GET().header("Cookie", COOKIE));

        assertThat(scrittura.statusCode()).isEqualTo(403);
        assertThat(lettura.statusCode()).isEqualTo(401);
        assertThat(lettura.body()).contains("\"codice\":\"UNAUTHORIZED\"");
    }

    private HttpRequest.Builder richiesta() {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + porta + PERCORSO)).timeout(Duration.ofSeconds(10));
    }

    private static HttpResponse<String> invia(HttpRequest.Builder richiesta) throws Exception {
        return CLIENT.send(richiesta.build(), HttpResponse.BodyHandlers.ofString());
    }
}
