package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import it.unina.picus.shared.PostgresqlDiProva;

/**
 * #300, primo criterio, con PICUS e pagina di stato su host separati: {@code PICUS_STATO_URL} è l'indirizzo pubblico
 * del servizio di stato e {@code STATO_URL_ACCESSO} quello della pagina di accesso di PICUS. Ogni passaggio è una
 * richiesta HTTP vera all'indirizzo che il browser seguirebbe, senza cookie: dal login di PICUS (Tomcat su porta
 * libera) alla pagina sul servizio, alle sue risorse e di nuovo all'accesso di PICUS. Il caso dello stesso host
 * dietro il reverse proxy è in {@link StatoServiziDietroProxyTest}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(PostgresqlDiProva.class)
@DisplayName("#300 · Dal login di PICUS alla pagina di stato su un altro host, e ritorno")
class StatoServiziDalLoginTest {
    private static final ServizioStatoDiProva SERVIZIO = ServizioStatoDiProva.avvia();

    @LocalServerPort
    private int porta;

    private final VisitatoreHttp browser = new VisitatoreHttp();

    @DynamicPropertySource
    static void indirizzoPubblicoDellaPagina(DynamicPropertyRegistry registro) {
        registro.add("picus.stato-servizi.url", () -> SERVIZIO.pagina().toString());
    }

    @AfterAll
    static void fermaServizio() {
        SERVIZIO.close();
    }

    @BeforeEach
    void accessoDiPicus() {
        SERVIZIO.accessoA(picus("/login").toString());
        SERVIZIO.dimenticaRichieste();
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/login", "/login?error", "/login?logout"})
    @DisplayName("Senza sessione la pagina di accesso mostra un solo link «Stato dei servizi», all'indirizzo configurato")
    void linkNellaPaginaDiAccesso(String percorso) {
        HttpResponse<String> accesso = browser.apri(picus(percorso));

        assertThat(accesso.statusCode()).isEqualTo(200);
        assertThat(PaginaHtml.di(accesso.body()).linkStatoServizi()).containsExactly(SERVIZIO.pagina().toString());
    }

    @Test
    @DisplayName("Il link porta al servizio di stato, che risponde con la pagina, il suo stile, lo script e i dati")
    void linkSeguitoFinoAlServizio() {
        HttpResponse<String> accesso = browser.apri(picus("/login"));
        URI link = accesso.uri().resolve(PaginaHtml.di(accesso.body()).linkStatoServizi().getFirst());

        HttpResponse<String> pagina = browser.apri(link);

        assertThat(VisitatoreHttp.origine(pagina.uri())).as("chi risponde alla pagina")
            .isEqualTo(VisitatoreHttp.origine(SERVIZIO.base()))
            .isNotEqualTo(VisitatoreHttp.origine(picus("/")));
        assertThat(pagina.statusCode()).as("pagina di stato da " + link).isEqualTo(200);
        assertThat(pagina.headers().firstValue("Content-Type")).hasValueSatisfying(t -> assertThat(t).startsWith("text/html"));
        assertThat(PaginaHtml.di(pagina.body()).testo()).contains("Stato dei servizi");
        assertThat(pagina.headers().allValues("Set-Cookie")).as("cookie").isEmpty();

        List<String> risorse = PaginaHtml.di(pagina.body()).risorse();
        assertThat(risorse).extracting(risorsa -> URI.create(risorsa).getPath())
            .contains("stato.css", "stato.js", "stato.json");
        for (String risorsa : risorse) {
            URI indirizzo = pagina.uri().resolve(risorsa);
            HttpResponse<String> risposta = browser.apri(indirizzo);
            assertThat(VisitatoreHttp.origine(risposta.uri())).as("chi risponde a " + risorsa)
                .isEqualTo(VisitatoreHttp.origine(SERVIZIO.base()));
            assertThat(risposta.statusCode()).as("%s dalla pagina (%s)", risorsa, indirizzo).isEqualTo(200);
        }
        assertThat(SERVIZIO.richieste()).as("richieste arrivate al servizio")
            .contains("/stato/", "/stato/stato.css", "/stato/stato.js", "/stato/stato.json");
    }

    @Test
    @DisplayName("La CSP dell'accesso lascia leggere stato.json accanto alla pagina collegata, solo dall'origine del servizio")
    void statoLeggibileDallaPaginaDiAccesso() {
        HttpResponse<String> accesso = browser.apri(picus("/login"));
        URI dati = accesso.uri().resolve(PaginaHtml.di(accesso.body()).linkStatoServizi().getFirst()).resolve("stato.json");

        assertThat(accesso.headers().firstValue("Content-Security-Policy")).hasValueSatisfying(csp -> assertThat(csp)
            .endsWith("; connect-src 'self' " + VisitatoreHttp.origine(SERVIZIO.base())));
        HttpResponse<String> stato = browser.apri(dati);
        assertThat(VisitatoreHttp.origine(stato.uri())).isEqualTo(VisitatoreHttp.origine(SERVIZIO.base()));
        assertThat(stato.statusCode()).isEqualTo(200);
        assertThat(stato.body()).contains("\"riepilogo\"");
    }

    @Test
    @DisplayName("Dalla pagina sul servizio «Accedi a PICUS» riporta alla pagina di accesso di PICUS")
    void ritornoAPicus() {
        HttpResponse<String> pagina = browser.apri(SERVIZIO.pagina());
        List<String> accessi = PaginaHtml.di(pagina.body()).linkDiAccesso();
        assertThat(accessi).as("href e data-accesso").hasSize(2).containsOnly(picus("/login").toString());

        URI ritorno = pagina.uri().resolve(accessi.getFirst());
        HttpResponse<String> accesso = browser.apri(ritorno);

        assertThat(VisitatoreHttp.origine(accesso.uri())).as("chi risponde all'accesso")
            .isEqualTo(VisitatoreHttp.origine(picus("/")));
        assertThat(accesso.statusCode()).isEqualTo(200);
        assertThat(PaginaHtml.di(accesso.body()).haUnModulo()).as("modulo di accesso").isTrue();
        assertThat(SERVIZIO.richieste()).as("il ritorno non passa dal servizio di stato").doesNotContain("/login");
    }

    private URI picus(String percorso) {
        return URI.create("http://127.0.0.1:" + porta).resolve(percorso);
    }
}
