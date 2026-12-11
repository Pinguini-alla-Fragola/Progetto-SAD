package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import it.unina.picus.shared.PostgresqlDiProva;
import it.unina.picus.utenze.web.ProxyDiProva.Inoltro;

/**
 * #300, primo criterio, con PICUS e pagina di stato sullo stesso host dietro il reverse proxy, con la configurazione
 * predefinita: {@code PICUS_STATO_URL} vuoto, quindi il link «Stato servizi» è {@code /stato/}, e
 * {@code STATO_URL_ACCESSO} predefinito, quindi «Accedi a PICUS» è {@code /login}. Ogni passaggio è una richiesta
 * HTTP vera all'indirizzo pubblico del proxy, senza cookie, e si controlla quale applicazione l'ha ricevuta.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "picus.stato-servizi.url=")
@Import(PostgresqlDiProva.class)
@DisplayName("#300 · Dal login di PICUS alla pagina di stato dietro il reverse proxy, e ritorno")
class StatoServiziDietroProxyTest {
    private static final ServizioStatoDiProva SERVIZIO = ServizioStatoDiProva.avvia();
    private static final ProxyDiProva PROXY = ProxyDiProva.davantiA(SERVIZIO.base());

    @LocalServerPort
    private int porta;

    private final VisitatoreHttp browser = new VisitatoreHttp();

    @AfterAll
    static void fermaServizi() {
        PROXY.close();
        SERVIZIO.close();
    }

    @BeforeEach
    void instrada() {
        PROXY.picusA(URI.create("http://127.0.0.1:" + porta));
        SERVIZIO.accessoA("/login");
        PROXY.dimenticaInoltri();
    }

    @Test
    @DisplayName("Dal login il link /stato/ arriva al servizio di stato con pagina, stile, script e dati")
    void linkSeguitoFinoAlServizio() {
        HttpResponse<String> accesso = browser.apri(sito("/login"));
        assertThat(accesso.statusCode()).isEqualTo(200);
        List<String> link = PaginaHtml.di(accesso.body()).linkStatoServizi();
        assertThat(link).containsExactly("/stato/");

        HttpResponse<String> pagina = browser.apri(accesso.uri().resolve(link.getFirst()));

        assertThat(VisitatoreHttp.origine(pagina.uri())).as("stesso host pubblico")
            .isEqualTo(VisitatoreHttp.origine(PROXY.base()));
        assertThat(pagina.statusCode()).as("pagina di stato dal link").isEqualTo(200);
        assertThat(PaginaHtml.di(pagina.body()).testo()).contains("Stato dei servizi");
        assertThat(pagina.headers().allValues("Set-Cookie")).as("cookie").isEmpty();

        List<String> risorse = PaginaHtml.di(pagina.body()).risorse();
        assertThat(risorse).extracting(risorsa -> URI.create(risorsa).getPath())
            .contains("stato.css", "stato.js", "stato.json");
        for (String risorsa : risorse) {
            URI indirizzo = pagina.uri().resolve(risorsa);
            assertThat(browser.apri(indirizzo).statusCode()).as("%s dalla pagina (%s)", risorsa, indirizzo)
                .isEqualTo(200);
        }
        assertThat(PROXY.inoltri()).as("chi ha ricevuto le richieste").containsExactly(
            new Inoltro("/login", "picus"),
            new Inoltro("/stato/", "servizio-stato"),
            new Inoltro("/stato/stato.css", "servizio-stato"),
            new Inoltro("/stato/stato.js", "servizio-stato"),
            new Inoltro("/stato/stato.json", "servizio-stato"));
    }

    @Test
    @DisplayName("Anche /stato senza barra arriva al servizio e le risorse restano sotto /stato/")
    void percorsoSenzaBarra() {
        HttpResponse<String> pagina = browser.apri(sito("/stato"));

        assertThat(pagina.statusCode()).isEqualTo(200);
        assertThat(pagina.uri().getPath()).as("indirizzo finale dopo il redirect").isEqualTo("/stato/");
        assertThat(pagina.uri().resolve("stato.css").getPath()).isEqualTo("/stato/stato.css");
        assertThat(PROXY.inoltri()).extracting(Inoltro::destinazione).containsOnly("servizio-stato");
    }

    @Test
    @DisplayName("Dalla pagina di stato «Accedi a PICUS» riporta, attraverso il proxy, alla pagina di accesso di PICUS")
    void ritornoAPicus() {
        HttpResponse<String> pagina = browser.apri(sito("/stato/"));
        List<String> accessi = PaginaHtml.di(pagina.body()).linkDiAccesso();
        assertThat(accessi).as("href e data-accesso").hasSize(2).containsOnly("/login");
        PROXY.dimenticaInoltri();

        HttpResponse<String> accesso = browser.apri(pagina.uri().resolve(accessi.getFirst()));

        assertThat(accesso.statusCode()).isEqualTo(200);
        assertThat(PaginaHtml.di(accesso.body()).haUnModulo()).as("modulo di accesso").isTrue();
        assertThat(PROXY.inoltri()).as("chi ha ricevuto il ritorno").containsExactly(new Inoltro("/login", "picus"));
    }

    private URI sito(String percorso) {
        return PROXY.base().resolve(percorso);
    }
}
