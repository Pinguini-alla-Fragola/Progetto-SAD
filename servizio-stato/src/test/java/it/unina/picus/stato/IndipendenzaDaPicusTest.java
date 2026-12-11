package it.unina.picus.stato;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import it.unina.picus.stato.interno.applicazione.ProprietaStato;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;

/**
 * #300, secondo criterio: con l'applicazione principale ferma la pagina di stato resta raggiungibile. PICUS è
 * simulato da {@link PicusDiProva}, acceso all'avvio e fermato durante la prova; Rendicontazione e Oscuratore puntano
 * a porte dove non ascolta nessuno, come servizi mai partiti.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@DisplayName("#300 · Pagina di stato: indipendenza dall'applicazione principale")
class IndipendenzaDaPicusTest {
    private static final PicusDiProva PICUS = PicusDiProva.avvia();
    private static final StoricoDiProva STORICO = StoricoDiProva.nuovo();
    private static final List<String> PERCORSI_PUBBLICI =
        List.of("/stato/", "/stato/index.html", "/stato/stato.css", "/stato/stato.js", "/stato/andamento.js",
            "/stato/vista.js", "/stato/stato.json",
            "/actuator/health");

    @LocalServerPort
    private int porta;

    @Autowired
    private ApplicationContext contesto;

    @Autowired
    private ProprietaStato proprieta;

    private ClientStato client;

    @DynamicPropertySource
    static void serviziMonitorati(DynamicPropertyRegistry registro) {
        STORICO.registra(registro);
        registro.add("STATO_PICUS_URL", () -> PICUS.indirizzoSalute().toString());
        registro.add("STATO_RENDICONTAZIONE_URL", () -> PicusDiProva.indirizzoSenzaServizio().toString());
        registro.add("STATO_OSCURATORE_URL", () -> PicusDiProva.indirizzoSenzaServizio().toString());
    }

    @AfterAll
    static void spegni() {
        PICUS.close();
    }

    @BeforeEach
    void client() {
        client = new ClientStato(porta);
    }

    @Test
    @DisplayName("Il servizio non contiene PICUS, il driver PostgreSQL né una connessione a un database")
    void nessunaDipendenzaDaPicus() {
        ClassLoader classi = getClass().getClassLoader();

        assertThatThrownBy(() -> Class.forName("it.unina.picus.PicusApplication", false, classi))
            .as("applicazione principale nel classpath").isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("org.postgresql.Driver", false, classi))
            .as("driver PostgreSQL nel classpath").isInstanceOf(ClassNotFoundException.class);
        assertThat(contesto.getBeanNamesForType(DataSource.class)).as("DataSource nel contesto").isEmpty();
    }

    @Test
    @DisplayName("Con Rendicontazione e Oscuratore mai partiti il servizio pubblica comunque pagina e dati")
    void serviziAccessoriMaiPartiti() {
        for (String percorso : PERCORSI_PUBBLICI) {
            assertThat(client.get(percorso).statusCode()).as("GET " + percorso).isEqualTo(200);
        }
        Map<String, Object> dati = ContrattoStatoPubblico.verifica(client.get("/stato/stato.json").body());

        for (Map<String, Object> componente : ContrattoStatoPubblico.oggetti(dati, "componenti")) {
            if (List.of("rendicontazione", "oscuratore").contains(componente.get("id"))) {
                assertThat(componente.get("stato")).as("stato di %s, che non risponde", componente.get("id"))
                    .isIn("SCONOSCIUTO", "NON_DISPONIBILE");
            }
        }
        assertThat(dati.get("riepilogo")).as("riepilogo con servizi che non rispondono").isNotEqualTo("OPERATIVO");
    }

    @Test
    @DisplayName("Fermata l'applicazione principale, pagina, risorse, dati e health restano raggiungibili")
    void picusFermatoDuranteLaConsultazione() {
        assertThat(PICUS.acceso()).as("PICUS di prova acceso prima della prova").isTrue();
        List<String> componentiPrima = idComponenti(client.get("/stato/stato.json").body());

        PICUS.ferma();
        assertThat(rispondeAncora(PICUS.indirizzoSalute())).as("PICUS di prova davvero fermo").isFalse();

        for (String percorso : PERCORSI_PUBBLICI) {
            HttpResponse<String> risposta = client.get(percorso);
            assertThat(risposta.statusCode()).as("GET %s con PICUS fermo", percorso).isEqualTo(200);
        }
        HttpResponse<String> pagina = client.apri("/stato/");
        for (String risorsa : ClientStato.risorseDellaPagina(pagina.body())) {
            assertThat(client.apri(pagina.uri().resolve(risorsa)).statusCode())
                .as("%s con PICUS fermo", risorsa).isEqualTo(200);
        }
        String dati = client.get("/stato/stato.json").body();
        ContrattoStatoPubblico.verifica(dati);
        assertThat(idComponenti(dati)).as("componenti pubblicati con PICUS fermo")
            .isEqualTo(componentiPrima)
            .isEqualTo(proprieta.componenti().stream().map(ComponenteMonitorato::id).toList());
    }

    private static List<String> idComponenti(String json) {
        return ContrattoStatoPubblico.oggetti(ContrattoStatoPubblico.verifica(json), "componenti").stream()
            .map(componente -> (String) componente.get("id"))
            .toList();
    }

    private static boolean rispondeAncora(URI indirizzo) {
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress(indirizzo.getHost(), indirizzo.getPort()), 1000);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
