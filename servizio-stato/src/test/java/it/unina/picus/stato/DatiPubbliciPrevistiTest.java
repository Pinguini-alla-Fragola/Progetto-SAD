package it.unina.picus.stato;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.stato.interno.applicazione.ProprietaStato;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;

/**
 * #300, secondo criterio: la risposta pubblica espone solo i dati previsti dal contratto di
 * {@code docs/altro/pagina-stato-servizi.md}. Gli indirizzi interni dei servizi monitorati hanno un percorso riconoscibile
 * ({@value #MARCATORE_INTERNO}), così si può controllare che non compaiano in nessuna risposta: dati, pagina, health
 * e pagine d'errore.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@DisplayName("#300 · Pagina di stato: la risposta pubblica espone solo i dati previsti")
class DatiPubbliciPrevistiTest {
    private static final String MARCATORE_INTERNO = "indirizzo-interno-di-prova";
    private static final String PICUS_INTERNO = indirizzoInterno("picus");
    private static final String RENDICONTAZIONE_INTERNA = indirizzoInterno("rendicontazione");
    private static final String OSCURATORE_INTERNO = indirizzoInterno("oscuratore");
    private static final StoricoDiProva STORICO = StoricoDiProva.nuovo();

    @LocalServerPort
    private int porta;

    @Autowired
    private ProprietaStato proprieta;

    private ClientStato client;

    @DynamicPropertySource
    static void serviziMonitorati(DynamicPropertyRegistry registro) {
        STORICO.registra(registro);
        registro.add("STATO_PICUS_URL", () -> PICUS_INTERNO);
        registro.add("STATO_RENDICONTAZIONE_URL", () -> RENDICONTAZIONE_INTERNA);
        registro.add("STATO_OSCURATORE_URL", () -> OSCURATORE_INTERNO);
    }

    /** Porta chiusa di {@code 127.0.0.1} con un percorso riconoscibile: se interrogata, rifiuta subito. */
    private static String indirizzoInterno(String servizio) {
        return PicusDiProva.indirizzoSenzaServizio().resolve("/" + MARCATORE_INTERNO + "/" + servizio + "/actuator/health")
            .toString();
    }

    @BeforeEach
    void client() {
        client = new ClientStato(porta);
    }

    @Test
    @DisplayName("stato.json ha solo i campi e i valori del contratto")
    void soloCampiDelContratto() {
        HttpResponse<String> risposta = client.get("/stato/stato.json");

        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(risposta.headers().firstValue("Content-Type")).hasValueSatisfying(
            tipo -> assertThat(tipo).startsWith("application/json"));
        ContrattoStatoPubblico.verifica(risposta.body());
    }

    @Test
    @DisplayName("I componenti pubblicati sono quelli configurati, nello stesso ordine e con il loro nome")
    void componentiConfigurati() {
        Map<String, Object> dati = ContrattoStatoPubblico.verifica(client.get("/stato/stato.json").body());

        List<String> pubblicati = ContrattoStatoPubblico.oggetti(dati, "componenti").stream()
            .map(componente -> componente.get("id") + "=" + componente.get("nome"))
            .toList();
        assertThat(pubblicati).isEqualTo(proprieta.componenti().stream()
            .map(componente -> componente.id() + "=" + componente.nome())
            .toList());
    }

    @Test
    @DisplayName("Nessun servizio che non risponde è dichiarato operativo")
    void nessunoStatoInventato() {
        Map<String, Object> dati = ContrattoStatoPubblico.verifica(client.get("/stato/stato.json").body());

        assertThat(ContrattoStatoPubblico.oggetti(dati, "componenti"))
            .allSatisfy(componente -> assertThat(componente.get("stato")).as("stato di " + componente.get("id"))
                .isIn("SCONOSCIUTO", "NON_DISPONIBILE"));
        assertThat(dati.get("riepilogo")).isIn("RILEVAZIONE_SCADUTA", "INTERRUZIONE");
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/stato/stato.json", "/stato/", "/stato/index.html", "/stato/stato.js", "/actuator/health",
        "/stato/inesistente.json", "/actuator/env", "/error"})
    @DisplayName("Indirizzi interni, porte e configurazione dei servizi non compaiono in nessuna risposta")
    void nessunIndirizzoInterno(String percorso) {
        String corpo = client.get(percorso).body();

        assertThat(corpo).doesNotContain(MARCATORE_INTERNO, "actuator/health", "urlHealth", "url-health",
            "essenziale", "picus-webapp", "picus-oscuramento");
        for (ComponenteMonitorato componente : proprieta.componenti()) {
            assertThat(corpo).doesNotContain(componente.urlHealth().getAuthority());
        }
    }

    @Test
    @DisplayName("stato.json non contiene indirizzi di nessun tipo")
    void datiSenzaIndirizzi() {
        assertThat(client.get("/stato/stato.json").body()).doesNotContain("://", "127.0.0.1", "localhost");
    }

    @Test
    @DisplayName("Lo stato di salute dice solo UP, senza componenti né dettagli")
    void saluteSenzaDettagli() {
        HttpResponse<String> risposta = client.get("/actuator/health");
        Map<String, Object> salute = JsonPath.read(risposta.body(), "$");

        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(salute).containsEntry("status", "UP").doesNotContainKeys("components", "details");
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/actuator", "/actuator/env", "/actuator/info", "/actuator/beans", "/actuator/configprops",
        "/actuator/mappings", "/actuator/metrics", "/actuator/heapdump", "/actuator/health/diskSpace",
        "/pagina-stato/index.html", "/application.yml", "/login", "/logout", "/error"})
    @DisplayName("Nessun altro endpoint, file di configurazione o pagina interna è raggiungibile")
    void altriPercorsiNonRaggiungibili(String percorso) {
        assertThat(client.get(percorso).statusCode()).as("GET " + percorso).isIn(403, 404);
    }

    @ParameterizedTest(name = "{0} /stato/stato.json")
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    @DisplayName("I dati pubblici sono in sola lettura")
    void scrittureNegate(String metodo) {
        assertThat(client.invia(metodo, "/stato/stato.json", "Content-Type", "application/json").statusCode())
            .isEqualTo(403);
        ContrattoStatoPubblico.verifica(client.get("/stato/stato.json").body());
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/stato/inesistente.json", "/qualunque", "/error"})
    @DisplayName("Le pagine d'errore non riportano messaggi, eccezioni o tracce")
    void erroriSenzaDettagli(String percorso) {
        HttpResponse<String> risposta = client.get(percorso, "Accept", "application/json");
        Map<String, Object> errore = JsonPath.read(risposta.body(), "$");

        assertThat(risposta.statusCode()).isIn(403, 404);
        assertThat(errore.keySet()).isSubsetOf("timestamp", "status", "error", "path");
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/stato/", "/stato/stato.json"})
    @DisplayName("Le risposte pubbliche hanno le intestazioni di sicurezza")
    void intestazioniDiSicurezza(String percorso) {
        HttpResponse<String> risposta = client.get(percorso);

        assertThat(risposta.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
        assertThat(risposta.headers().firstValue("Referrer-Policy")).hasValue("no-referrer");
        assertThat(risposta.headers().firstValue("Content-Security-Policy"))
            .hasValueSatisfying(csp -> assertThat(csp).contains("frame-ancestors 'none'"));
    }
}
