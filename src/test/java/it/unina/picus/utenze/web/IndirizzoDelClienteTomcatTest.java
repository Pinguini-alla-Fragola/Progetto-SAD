package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Indirizzo del client e HTTPS su Tomcat reale, con e senza reverse proxy. Il limite per IP sulla verifica dei link
 * di recupero vale qui una richiesta ogni 5 minuti: due richieste dallo stesso client contano come due indirizzi
 * solo se l'applicazione legge {@code X-Forwarded-For}. Il client di prova si collega da 127.0.0.1, che Tomcat
 * considera un proxy fidato.
 */
@DisplayName("Indirizzo del client e HTTPS dietro un reverse proxy (Tomcat reale)")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.servlet.session.cookie.secure=false",
        "picus.utenze.recupero.link.max-richieste=1"
})
class IndirizzoDelClienteTomcatTest {

    @Nested
    @DisplayName("Con PICUS_FORWARD_HEADERS=native")
    @TestPropertySource(properties = {
            "spring.datasource.url=jdbc:h2:mem:indirizzo-dietro-proxy",
            "PICUS_FORWARD_HEADERS=native"
    })
    class DietroUnProxy extends Prova {

        @Test
        @DisplayName("Il limite per IP vale per l'indirizzo del client indicato dal proxy")
        void limitePerIndirizzoDelClient() throws Exception {
            assertThat(verifica("203.0.113.10").statusCode()).isEqualTo(200);
            assertThat(verifica("203.0.113.11").statusCode()).as("un altro client").isEqualTo(200);
            assertThat(verifica("203.0.113.10").statusCode()).as("lo stesso client").isEqualTo(429);
        }

        @Test
        @DisplayName("Con X-Forwarded-Proto https la risposta porta l'header HSTS")
        void hstsDietroUnProxyHttps() throws Exception {
            var risposta = pagina("https");

            assertThat(risposta.headers().firstValue("Strict-Transport-Security")).isPresent();
        }
    }

    @Nested
    @DisplayName("Senza proxy (valore predefinito)")
    @TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:indirizzo-senza-proxy")
    class SenzaProxy extends Prova {

        @Test
        @DisplayName("Un X-Forwarded-For inviato dal client non cambia il suo indirizzo")
        void xForwardedForIgnorato() throws Exception {
            assertThat(verifica("203.0.113.20").statusCode()).isEqualTo(200);
            assertThat(verifica("203.0.113.21").statusCode()).isEqualTo(429);
        }

        @Test
        @DisplayName("Un X-Forwarded-Proto inviato dal client non attiva HSTS su HTTP")
        void xForwardedProtoIgnorato() throws Exception {
            var risposta = pagina("https");

            assertThat(risposta.headers().firstValue("Strict-Transport-Security")).isEmpty();
        }
    }

    @Nested
    @DisplayName("Limite per IP su login, recupero e attivazione")
    @TestPropertySource(properties = {
            "spring.datasource.url=jdbc:h2:mem:indirizzo-limite-ingressi",
            "picus.utenze.ingressi.max-richieste=2"
    })
    class LimiteSugliIngressi extends Prova {

        @Test
        @DisplayName("Oltre la soglia il login risponde 429 prima della verifica delle credenziali")
        void loginOltreLaSoglia() throws Exception {
            assertThat(login().statusCode()).isEqualTo(401);
            assertThat(login().statusCode()).isEqualTo(401);

            var risposta = login();

            assertThat(risposta.statusCode()).isEqualTo(429);
            assertThat(risposta.headers().firstValue("Retry-After")).hasValue("300");
            assertThat(risposta.body()).contains(LimitatoreIngressiFilter.MESSAGGIO_TROPPE_RICHIESTE);
        }
    }

    /** Client HTTP con sessione e token CSRF, come la pagina del link. */
    abstract static class Prova {

        @LocalServerPort
        private int porta;
        @Autowired
        private JsonMapper json;

        private HttpClient client;
        private JsonNode csrf;

        @BeforeEach
        void apriSessione() throws Exception {
            client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                    .cookieHandler(new CookieManager()).build();
            var risposta = client.send(richiesta("/api/auth/csrf").GET().build(), HttpResponse.BodyHandlers.ofString());
            csrf = json.readTree(risposta.body());
        }

        HttpResponse<String> verifica(String indirizzoDichiarato) throws Exception {
            var richiesta = richiesta("/api/auth/recupera/verifica")
                    .header("Content-Type", "application/json")
                    .header("X-Forwarded-For", indirizzoDichiarato)
                    .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                    .POST(HttpRequest.BodyPublishers.ofString("{\"token\":\"token-inventato\"}"))
                    .build();
            return client.send(richiesta, HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> login() throws Exception {
            var richiesta = richiesta("/api/auth/login")
                    .header("Content-Type", "application/json")
                    .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                    .POST(HttpRequest.BodyPublishers.ofString(
                            "{\"email\":\"nessuno@picus.test\",\"password\":\"Password-sbagliata-1\"}"))
                    .build();
            return client.send(richiesta, HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> pagina(String protocolloDichiarato) throws Exception {
            var richiesta = richiesta("/login").header("X-Forwarded-Proto", protocolloDichiarato).GET().build();
            return client.send(richiesta, HttpResponse.BodyHandlers.ofString());
        }

        private HttpRequest.Builder richiesta(String percorso) {
            return HttpRequest.newBuilder(URI.create("http://localhost:" + porta + percorso));
        }
    }
}
