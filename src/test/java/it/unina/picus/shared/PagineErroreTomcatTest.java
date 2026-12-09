package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Su Tomcat reale ogni errore di una pagina HTML mostra la pagina di PICUS e mai quella predefinita di Spring Boot
 * (Whitelabel): l'area di un altro ruolo, un indirizzo inesistente, un modulo inviato con un token CSRF scaduto e
 * {@code /error} aperto direttamente. Con la sessione la pagina prende il tema dell'account.
 */
@DisplayName("Pagine di errore HTML di PICUS (Tomcat reale)")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.servlet.session.cookie.secure=false"
})
@Import(PostgresqlDiProva.class)
class PagineErroreTomcatTest {

    private static final String PASSWORD = "prova-" + UUID.randomUUID();
    private static final Pattern CSRF = Pattern.compile("\"(headerName|token)\"\\s*:\\s*\"([^\"]+)\"");

    @LocalServerPort
    private int porta;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;

    private HttpClient client;
    private UUID banco;

    @BeforeEach
    void preparaAccount() {
        var dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco di prova");
        jdbc.update("update utenze_account set password_hash = ?, tema = 'BANCO_ALIMENTARE', aspetto = 'SCURO'"
                + " where id = ?", encoder.encode(PASSWORD), banco);
        client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .cookieHandler(new CookieManager()).build();
    }

    @Test
    @DisplayName("Il Banco nell'area delle OPT: 403 che dice con quale ruolo è entrato, con il suo tema")
    void areaDiUnAltroRuolo() throws Exception {
        accedi();

        var risposta = pagina("/opt/dashboard");

        assertThat(risposta.statusCode()).isEqualTo(403);
        assertPaginaPicus(risposta);
        assertThat(risposta.body()).contains("Questa pagina non è della tua area", "<strong>Banco</strong>",
                "Accedi con un altro account", "data-tema=\"BANCO_ALIMENTARE\"", "data-aspetto=\"SCURO\"");
    }

    @Test
    @DisplayName("Un indirizzo che non esiste: 404 con il tema dell'account")
    void indirizzoInesistente() throws Exception {
        accedi();

        var risposta = pagina("/pagina-che-non-esiste");

        assertThat(risposta.statusCode()).isEqualTo(404);
        assertPaginaPicus(risposta);
        assertThat(risposta.body()).contains("Pagina non trovata", "data-aspetto=\"SCURO\"");
    }

    @Test
    @DisplayName("Un modulo con il token CSRF scaduto: 403 che parla di pagina scaduta, non di ruolo")
    void tokenCsrfScaduto() throws Exception {
        var risposta = client.send(richiesta("/logout").header("Accept", "text/html")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("_csrf=scaduto")).build(), HttpResponse.BodyHandlers.ofString());

        assertThat(risposta.statusCode()).isEqualTo(403);
        assertPaginaPicus(risposta);
        assertThat(risposta.body()).contains("La pagina è scaduta").doesNotContain("della tua area");
    }

    @Test
    @DisplayName("/error aperto direttamente: 500 con il suo codice, senza sessione e senza tema")
    void erroreDiretto() throws Exception {
        var risposta = pagina("/error");

        assertThat(risposta.statusCode()).isEqualTo(500);
        assertPaginaPicus(risposta);
        assertThat(risposta.body()).contains("Qualcosa non ha funzionato", ">500<")
                .doesNotContain("999", "data-tema=");
    }

    private static void assertPaginaPicus(HttpResponse<String> risposta) {
        assertThat(risposta.headers().firstValue("Content-Type")).hasValueSatisfying(
                tipo -> assertThat(tipo).startsWith("text/html"));
        assertThat(risposta.body()).contains("class=\"error-shell\"", "Torna all’area di lavoro")
                .doesNotContain("Whitelabel");
    }

    private void accedi() throws Exception {
        String email = jdbc.queryForObject("select email from utenze_account where id = ?", String.class, banco);
        var csrf = client.send(richiesta("/api/auth/csrf").GET().build(), HttpResponse.BodyHandlers.ofString());
        String intestazione = null;
        String token = null;
        for (Matcher campo = CSRF.matcher(csrf.body()); campo.find(); ) {
            if ("headerName".equals(campo.group(1))) {
                intestazione = campo.group(2);
            } else {
                token = campo.group(2);
            }
        }
        var accesso = client.send(richiesta("/api/auth/login").header(intestazione, token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(accesso.statusCode()).isEqualTo(204);
    }

    private HttpResponse<String> pagina(String percorso) throws Exception {
        return client.send(richiesta(percorso).header("Accept", "text/html").GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder richiesta(String percorso) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + porta + percorso));
    }
}
