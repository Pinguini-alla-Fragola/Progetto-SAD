package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.PostgresqlDiProva;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Nome dell'allegato con lettere non latine (#490), su Tomcat reale: è Tomcat a leggere l'intestazione di ogni parte,
 * con il suo limite, prima delle regole dell'applicazione. MockMvc non lo applica.
 */
@Tag("issue-490")
@DisplayName("#490 Allegati con un nome Unicode lungo (Tomcat reale)")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.servlet.session.cookie.secure=false")
@Import(PostgresqlDiProva.class)
class AllegatoNomeUnicodeTomcatTest {

    private static final String CONFINE = "picus-allegato-unicode";
    private static final String PASSWORD = "Password-di-prova-1";
    private static final byte[] CONTENUTO = "Text attachment with a Japanese filename."
            .getBytes(StandardCharsets.UTF_8);

    @LocalServerPort
    private int porta;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JsonMapper json;

    private HttpClient client;
    private JsonNode csrf;

    @BeforeEach
    void accediComeBanco() throws Exception {
        new DatiSintetici(jdbc).opt("OPT destinataria allegati", "napoli");
        String email = UUID.randomUUID() + "@picus.test";
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, 'Banco sintetico', 'BANCO', 'ATTIVO')
                """, UUID.randomUUID(), email, passwordEncoder.encode(PASSWORD));
        client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .cookieHandler(new CookieManager()).build();
        csrf = tokenCsrf();
        var accesso = richiesta("/api/auth/login")
                .header("Content-Type", "application/json")
                .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                .POST(HttpRequest.BodyPublishers.ofString(
                        json.writeValueAsString(Map.of("email", email, "password", PASSWORD))));
        assertThat(invia(accesso).statusCode()).isEqualTo(204);
        csrf = tokenCsrf();
    }

    @Test
    @DisplayName("Un TXT di 41 byte con 164 caratteri giapponesi nel nome è accettato")
    void nomeGiapponeseEntroIlLimite() throws Exception {
        String nome = "報告".repeat(80) + ".txt";

        var risposta = inviaConAllegato(nome);

        assertThat(risposta.statusCode()).as(risposta.body()).isEqualTo(201);
    }

    @Test
    @DisplayName("Un nome che supera anche l'intestazione della parte è segnalato come nome troppo lungo")
    void nomeOltreLIntestazione() throws Exception {
        String nome = "報".repeat(1_500) + ".txt";

        var risposta = inviaConAllegato(nome);

        assertThat(risposta.statusCode()).isEqualTo(400);
        assertThat(json.readTree(risposta.body()).get("campi").get("files").asText())
                .isEqualTo("Il nome di un allegato è troppo lungo");
    }

    private HttpResponse<String> inviaConAllegato(String nomeFile) throws Exception {
        var corpo = new ByteArrayOutputStream();
        corpo.writeBytes(("--" + CONFINE + "\r\n"
                + "Content-Disposition: form-data; name=\"dati\"\r\n"
                + "Content-Type: application/json\r\n\r\n"
                + "{\"titolo\":\"Allegato con nome lungo\",\"contenuto\":\"Testo di prova\","
                + "\"destinatariTipo\":\"TUTTE_LE_OPT\"}\r\n"
                + "--" + CONFINE + "\r\n"
                + "Content-Disposition: form-data; name=\"files\"; filename=\"" + nomeFile + "\"\r\n"
                + "Content-Type: text/plain\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        corpo.writeBytes(CONTENUTO);
        corpo.writeBytes(("\r\n--" + CONFINE + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var richiesta = richiesta("/api/comunicazioni")
                .header("Content-Type", "multipart/form-data; boundary=" + CONFINE)
                .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                .POST(HttpRequest.BodyPublishers.ofByteArray(corpo.toByteArray()));
        return invia(richiesta);
    }

    private JsonNode tokenCsrf() throws Exception {
        var risposta = invia(richiesta("/api/auth/csrf").GET());
        assertThat(risposta.statusCode()).isEqualTo(200);
        return json.readTree(risposta.body());
    }

    private HttpRequest.Builder richiesta(String percorso) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + porta + percorso))
                .timeout(Duration.ofSeconds(20));
    }

    private HttpResponse<String> invia(HttpRequest.Builder richiesta) throws Exception {
        return client.send(richiesta.build(), HttpResponse.BodyHandlers.ofString());
    }
}
