package it.unina.picus.stato;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * #300, primo criterio, sul servizio di stato indipendente (#298): la pagina si apre dall'indirizzo diretto senza
 * sessione, carica stile, script e dati senza credenziali e porta all'accesso di PICUS configurato. Le richieste
 * sono HTTP vere verso il Tomcat del servizio, fatte da un client senza cookie.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "stato.url-accesso=" + AccessoPubblicoPaginaStatoTest.ACCESSO)
@DisplayName("#300 · Pagina di stato: accesso pubblico dall'indirizzo diretto")
class AccessoPubblicoPaginaStatoTest {
    static final String ACCESSO = "https://picus.example.org/login";
    private static final StoricoDiProva STORICO = StoricoDiProva.nuovo();

    @LocalServerPort
    private int porta;

    private ClientStato client;

    @DynamicPropertySource
    static void serviziMonitorati(DynamicPropertyRegistry registro) {
        STORICO.registra(registro);
        // Nessun servizio monitorato è acceso: la pagina deve aprirsi comunque.
        registro.add("STATO_PICUS_URL", () -> PicusDiProva.indirizzoSenzaServizio().toString());
        registro.add("STATO_RENDICONTAZIONE_URL", () -> PicusDiProva.indirizzoSenzaServizio().toString());
        registro.add("STATO_OSCURATORE_URL", () -> PicusDiProva.indirizzoSenzaServizio().toString());
    }

    @BeforeEach
    void client() {
        client = new ClientStato(porta);
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/stato/", "/stato/index.html"})
    @DisplayName("Senza sessione l'indirizzo diretto risponde 200 con la pagina, senza cookie")
    void paginaSenzaSessione(String percorso) {
        HttpResponse<String> risposta = client.get(percorso);

        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(risposta.headers().firstValue("Content-Type")).hasValueSatisfying(
            tipo -> assertThat(tipo).startsWith("text/html"));
        assertThat(risposta.body()).contains("<h1>Stato dei servizi</h1>");
        assertThat(risposta.headers().allValues("Set-Cookie")).as("cookie").isEmpty();
    }

    /**
     * La pagina usa indirizzi relativi ({@code stato.css}, {@code stato.js}, {@code stato.json}): ogni indirizzo da
     * cui il servizio la serve deve lasciarli risolvere dentro {@code /stato/}, altrimenti si apre senza stile, senza
     * script e senza dati. Il browser segue i reindirizzamenti, quindi si risolve dall'indirizzo finale.
     */
    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/stato", "/stato/", "/stato/index.html"})
    @DisplayName("Da ogni indirizzo della pagina stile, script e dati si caricano senza sessione")
    void risorseDellaPaginaSenzaSessione(String percorso) {
        HttpResponse<String> pagina = client.apri(percorso);
        assertThat(pagina.statusCode()).as("pagina da " + percorso).isEqualTo(200);

        List<String> risorse = ClientStato.risorseDellaPagina(pagina.body());
        assertThat(risorse).as("risorse della pagina").extracting(risorsa -> URI.create(risorsa).getPath())
            .contains("stato.css", "stato.js", "stato.json");
        for (String risorsa : risorse) {
            URI indirizzo = pagina.uri().resolve(risorsa);
            HttpResponse<String> risposta = client.apri(indirizzo);
            assertThat(risposta.statusCode())
                .as("%s dalla pagina aperta su %s (risolto in %s)", risorsa, percorso, indirizzo.getPath())
                .isEqualTo(200);
            assertThat(risposta.headers().firstValue("Content-Type")).as("tipo di " + risorsa)
                .hasValueSatisfying(tipo -> assertThat(tipo).startsWith(tipoAtteso(indirizzo.getPath())));
        }
    }

    @Test
    @DisplayName("Il link «Accedi a PICUS» porta all'accesso configurato, con e senza JavaScript")
    void linkAllAccessoConfigurato() {
        String html = client.get("/stato/index.html").body();

        assertThat(ClientStato.accessoDichiarato(html)).as("data-accesso").hasValue(ACCESSO);
        assertThat(ClientStato.linkDiAccesso(html)).as("href dei link di accesso").containsExactly(ACCESSO);
        assertThat(html).as("nessun link al /login del servizio di stato").doesNotContain("\"/login\"");
    }

    @ParameterizedTest(name = "HEAD {0}")
    @ValueSource(strings = {"/stato/", "/stato/index.html", "/stato/stato.json", "/actuator/health"})
    @DisplayName("Un monitor di disponibilità può usare HEAD senza credenziali")
    void headSenzaSessione(String percorso) {
        assertThat(client.invia("HEAD", percorso).statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("I dati si leggono anche da una pagina ospitata su un altro host")
    void datiLeggibiliDaUnAltroHost() {
        HttpResponse<String> risposta = client.get("/stato/stato.json", "Origin", "https://stato.example.org");

        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(risposta.headers().firstValue("Access-Control-Allow-Origin")).hasValue("*");
        assertThat(risposta.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
    }

    @Test
    @DisplayName("Visitare la pagina non apre sessioni: nessuna risposta imposta cookie")
    void nessunaSessione() {
        for (String percorso : List.of("/stato/", "/stato/stato.css", "/stato/stato.js", "/stato/stato.json",
            "/actuator/health", "/stato/inesistente.json", "/qualunque")) {
            assertThat(client.get(percorso).headers().allValues("Set-Cookie")).as("cookie da " + percorso).isEmpty();
        }
    }

    private static String tipoAtteso(String risorsa) {
        if (risorsa.endsWith(".css")) {
            return "text/css";
        }
        if (risorsa.endsWith(".js")) {
            return "text/javascript";
        }
        return "application/json";
    }
}
