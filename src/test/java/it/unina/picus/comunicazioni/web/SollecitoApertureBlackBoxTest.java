package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.WebApplicationContext;

import it.unina.picus.comunicazioni.web.PostaDiProvaAvvisi.Email;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi.Account;

/*
G5 della #324 (US-262): ogni sollecito, chiesto con POST /api/comunicazioni/{id}/sollecito, è una campagna nuova.
Con almeno 10 non confermati riceve un codice suo; con 9 non confermati parte senza immagine, anche se il primo invio
l'aveva. Valori limite 10 e 9 sui destinatari misurabili del sollecito.
*/
@Tag("US-262")
@DisplayName("US-262 · G5 · Il sollecito è una campagna nuova, con la sua soglia")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = ApertureEmailHttp.POSTA_US262)
@Execution(ExecutionMode.SAME_THREAD)
class SollecitoApertureBlackBoxTest extends BlackBoxPostgresTest {

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private PostaDiProvaAvvisi posta;

    @Autowired
    private OrologioDiProva orologio;

    private ApertureEmailHttp aperture;
    private Account banco;

    @BeforeEach
    void prepara() {
        aperture = new ApertureEmailHttp(web, scenario, posta, orologio);
        banco = scenario.banco();
    }

    @AfterEach
    void ripristina() {
        posta.ripristinaTutti();
    }

    @Test
    @DisplayName("G5 · Sollecito a 10 non confermati: riceve un codice diverso da quello del primo invio")
    void sollecitoConCodiceNuovo() throws Exception {
        aperture.riservaMese();
        List<Account> gruppo = aperture.misurabili(ApertureEmailHttp.SOGLIA);
        UUID comunicazione = aperture.invia(banco, gruppo, "COMUNICAZIONE");
        aperture.attendiEmail(gruppo, 1);
        String primo = aperture.codiceComune(gruppo, 1);

        assertThat(aperture.sollecita(banco, comunicazione)).isEqualTo(ApertureEmailHttp.SOGLIA);
        aperture.attendiEmail(gruppo, 2);

        String sollecito = aperture.codiceComune(gruppo, 2);
        assertThat(sollecito).as("codice della campagna del sollecito").isNotEqualTo(primo);
    }

    @Test
    @DisplayName("G5 · Un destinatario conferma e ne restano 9: il sollecito parte senza immagine anche se il primo"
            + " invio l'aveva")
    void sollecitoSottoSogliaSenzaImmagine() throws Exception {
        aperture.riservaMese();
        List<Account> gruppo = aperture.misurabili(ApertureEmailHttp.SOGLIA);
        UUID comunicazione = aperture.invia(banco, gruppo, "COMUNICAZIONE");
        aperture.attendiEmail(gruppo, 1);
        aperture.codiceComune(gruppo, 1); // il primo invio ha l'immagine

        Account lettore = gruppo.getFirst();
        ApertureEmailHttp.json(aperture.api(lettore, post("/api/comunicazioni/{id}/ricezione", comunicazione)), 200);
        List<Account> nonConfermati = gruppo.subList(1, gruppo.size());

        assertThat(aperture.sollecita(banco, comunicazione)).isEqualTo(ApertureEmailHttp.SOGLIA - 1);
        aperture.attendiEmail(nonConfermati, 2);

        for (Account destinatario : nonConfermati) {
            Email seconda = aperture.ricevute(destinatario).get(1);
            assertThat(ApertureEmailHttp.senzaMisurazione(seconda)).as("sollecito di " + destinatario.email()
                    + " senza immagine né preferenze").isTrue();
        }
        assertThat(aperture.ricevute(lettore)).as("chi ha confermato non riceve il sollecito").hasSize(1);
    }
}
