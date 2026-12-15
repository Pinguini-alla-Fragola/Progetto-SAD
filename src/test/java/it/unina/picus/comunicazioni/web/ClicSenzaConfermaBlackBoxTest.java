package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.WebApplicationContext;

import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi.Account;

/*
C3 della #324 (US-262, contratto della #680): il clic sul pulsante non è una conferma di lettura (#56), in nessuna delle
due modalità di /api/comunicazioni/lettura. Nella modalità «all'apertura» la conferma la chiede lo script della pagina
(POST .../ricezione?origine=APERTURA) quando la pagina si apre nel browser: il redirect con il codice e la pagina resa
dal server, da soli, non confermano. Controllo positivo: la conferma esplicita, con l'origine che la modalità prevede,
fa salire confermate e lascia emailAperte invariato. La modalità torna quella letta all'inizio.
*/
@Tag("US-262")
@DisplayName("US-262 · C3 · Il clic sul pulsante non conferma la lettura")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = ClicEmailHttp.POSTA_US262)
@Execution(ExecutionMode.SAME_THREAD)
class ClicSenzaConfermaBlackBoxTest extends BlackBoxPostgresTest {

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private PostaDiProvaAvvisi posta;

    @Autowired
    private OrologioDiProva orologio;

    private ClicEmailHttp clic;
    private Account banco;
    private boolean letturaIniziale;

    @BeforeEach
    void prepara() throws Exception {
        clic = new ClicEmailHttp(web, scenario, posta, orologio);
        banco = scenario.banco();
        letturaIniziale = clic.letturaAllApertura(banco);
    }

    /** La modalità di conferma è globale: torna quella letta all'inizio. */
    @AfterEach
    void ripristina() throws Exception {
        if (clic.letturaAllApertura(banco) != letturaIniziale) {
            clic.lettura(banco, letturaIniziale);
        }
        posta.ripristinaTutti();
    }

    @ParameterizedTest(name = "C3 · conferma all''apertura = {0}: redirect del clic e pagina resa dal server non"
            + " confermano; la conferma esplicita alza confermate e lascia emailAperte")
    @ValueSource(booleans = {false, true})
    void clicNonConferma(boolean confermaAllApertura) throws Exception {
        clic.lettura(banco, confermaAllApertura);
        List<Account> gruppo = clic.opt(2);
        Account lettore = gruppo.getFirst();
        String titolo = ClicEmailHttp.titolo("C3");
        UUID id = clic.invia(banco, titolo, gruppo);
        clic.attendiEmail(gruppo, 1);
        String codice = clic.codice(lettore, id, 1);

        ClicEmailHttp.assertRitornoSenzaCodice(clic.clic(lettore, id, codice), id);
        assertThat(clic.come(lettore, get("/comunicazioni/{id}", id).accept(MediaType.TEXT_HTML)).getStatus())
                .as("pagina resa dal server dopo il redirect").isEqualTo(200);

        Map<String, Object> dopoClic = clic.riga(banco, titolo, id);
        assertThat(dopoClic).containsEntry("emailAperte", 1).containsEntry("confermate", 0);
        assertThat(riscontri(id)).allSatisfy(r -> assertThat(r.get("confermataIl")).isNull());

        // Controllo positivo: la conferma esplicita, come la chiede la modalità scelta.
        String origine = confermaAllApertura ? "APERTURA" : "PULSANTE";
        ClicEmailHttp.json(clic.api(lettore, post("/api/comunicazioni/{id}/ricezione", id).param("origine", origine)),
                200);
        assertThat(clic.riga(banco, titolo, id)).containsEntry("confermate", 1).containsEntry("emailAperte", 1);
        assertThat(riscontri(id)).filteredOn(r -> r.get("confermataIl") != null).singleElement()
                .satisfies(r -> assertThat(r.get("destinatarioId")).isEqualTo(lettore.id().toString()));
    }

    private List<Map<String, Object>> riscontri(UUID id) throws Exception {
        return ClicEmailHttp.elenco(clic.api(banco, get("/api/comunicazioni/{id}/riscontri", id)), 200);
    }
}
