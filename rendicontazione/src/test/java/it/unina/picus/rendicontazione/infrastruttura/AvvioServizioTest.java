package it.unina.picus.rendicontazione.infrastruttura;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

import it.unina.picus.rendicontazione.ProvaConServizio;

/**
 * Il servizio parte con PostgreSQL e RabbitMQ, applica lo schema, risponde a liveness e readiness e accetta solo le
 * richieste con un token utente valido di PICUS.
 */
@DisplayName("Servizio di rendicontazione: avvio, schema, probe e token")
class AvvioServizioTest extends ProvaConServizio {

    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @LocalServerPort
    private int porta;

    @Autowired
    private JdbcClient jdbc;

    @Test
    @DisplayName("liveness e readiness rispondono UP")
    void probe() throws Exception {
        for (String percorso : List.of("/actuator/health/liveness", "/actuator/health/readiness", "/actuator/health")) {
            HttpResponse<String> risposta = richiesta(percorso, null);
            assertThat(risposta.statusCode()).as(percorso).isEqualTo(200);
            assertThat(risposta.body()).as(percorso).contains("\"status\":\"UP\"");
        }
    }

    @Test
    @DisplayName("lo schema V1 ha le tabelle, le due finestre e i nomi dei vincoli di PICUS")
    void schema() {
        assertThat(jdbc.sql("select tipo from finestre_rettifica order by tipo").query(String.class).list())
            .containsExactly("OPERATORE", "OPT");
        List<String> vincoli = jdbc.sql("""
                select conname from pg_constraint
                where conrelid in ('schede'::regclass, 'finestre_rettifica'::regclass) and contype in ('u', 'c')
                order by conname""").query(String.class).list();
        assertThat(vincoli).containsExactly("ck_monitoraggio_finestre_rettifica_tipo",
            "ck_monitoraggio_schede_inquadramento", "ck_monitoraggio_schede_numeri", "ck_monitoraggio_schede_periodo",
            "ck_monitoraggio_schede_quadrature", "ck_monitoraggio_schede_tipo", "ck_monitoraggio_schede_versione",
            "uq_monitoraggio_schede_trimestre");
        assertThat(jdbc.sql("""
                select count(*) from information_schema.tables
                where table_schema = 'public'
                  and table_name in ('schede', 'finestre_rettifica', 'compilatori', 'outbox', 'messaggi_ricevuti')""")
            .query(Integer.class).single()).isEqualTo(5);
        assertThat(jdbc.sql("""
                select conrelid::regclass || ' -> ' || confrelid::regclass from pg_constraint
                where contype = 'f' order by 1""").query(String.class).list())
            .as("nessuna chiave esterna verso gli account di PICUS: solo le figure dichiarate nelle schede")
            .containsExactlyInAnyOrder("schede_figure -> schede", "schede_figure -> figure");
    }

    @Test
    @DisplayName("senza token: 401 con il corpo JSON degli errori di PICUS")
    void senzaToken() throws Exception {
        HttpResponse<String> risposta = richiesta("/api/monitoraggio/schede", null);

        assertThat(risposta.statusCode()).isEqualTo(401);
        assertThat(risposta.headers().firstValue("Content-Type")).hasValueSatisfying(
            tipo -> assertThat(tipo).startsWith("application/json"));
        assertThat(risposta.body()).contains("\"codice\":\"UNAUTHORIZED\"").contains("\"campi\":{}")
            .contains("\"messaggio\":\"" + RisposteSicurezza.NON_AUTENTICATO + "\"");
        assertThat(risposta.headers().firstValue("Set-Cookie")).isEmpty();
    }

    @Test
    @DisplayName("token per un altro destinatario, di un altro emittente, scaduto o con firma altrui: 401")
    void tokenRifiutati() throws Exception {
        UUID account = UUID.randomUUID();
        Instant prima = Instant.now().minus(Duration.ofMinutes(5));
        List<String> rifiutati = List.of(
            PICUS.token(account, "BANCO", dichiarazioni -> dichiarazioni.audience("utenze")),
            PICUS.token(account, "BANCO", dichiarazioni -> dichiarazioni.issuer("rendicontazione")),
            PICUS.token(account, "BANCO", dichiarazioni -> dichiarazioni.issueTime(Date.from(prima))
                .expirationTime(Date.from(prima.plusSeconds(60)))),
            PICUS.tokenConChiaveAltrui(account, "BANCO"),
            "non-un-token");
        for (String token : rifiutati) {
            HttpResponse<String> risposta = richiesta("/api/prova/identita", token);
            assertThat(risposta.statusCode()).as(token).isEqualTo(401);
            assertThat(risposta.body()).contains("\"codice\":\"UNAUTHORIZED\"");
        }
    }

    @Test
    @DisplayName("con un token valido il controller riceve account e ruolo dell'utente")
    void identitaDalToken() throws Exception {
        UUID account = UUID.randomUUID();

        HttpResponse<String> risposta = richiesta("/api/prova/identita", PICUS.token(account, "OPERATORE"));

        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(risposta.body()).contains("\"accountId\":\"" + account + "\"").contains("\"ruolo\":\"OPERATORE\"");
    }

    @Test
    @DisplayName("X-Request-Id di PICUS torna nella risposta")
    void idRichiesta() throws Exception {
        HttpRequest richiesta = HttpRequest.newBuilder(URI.create("http://localhost:" + porta + "/api/prova/identita"))
            .header("Authorization", "Bearer " + PICUS.token(UUID.randomUUID(), "BANCO"))
            .header(FiltroIdRichiesta.HEADER, "abc-123").GET().build();

        HttpResponse<String> risposta = CLIENT.send(richiesta, HttpResponse.BodyHandlers.ofString());

        assertThat(risposta.headers().firstValue(FiltroIdRichiesta.HEADER)).hasValue("abc-123");
    }

    @Test
    @DisplayName("le metriche Prometheus sono leggibili sulla rete interna")
    void metriche() throws Exception {
        HttpResponse<String> risposta = richiesta("/actuator/prometheus", null);

        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(risposta.body()).contains("jvm_memory_used_bytes");
    }

    private HttpResponse<String> richiesta(String percorso, String token) throws IOException, InterruptedException {
        HttpRequest.Builder richiesta = HttpRequest.newBuilder(URI.create("http://localhost:" + porta + percorso))
            .timeout(Duration.ofSeconds(10)).GET();
        if (token != null) {
            richiesta.header("Authorization", "Bearer " + token);
        }
        return CLIENT.send(richiesta.build(), HttpResponse.BodyHandlers.ofString());
    }
}
