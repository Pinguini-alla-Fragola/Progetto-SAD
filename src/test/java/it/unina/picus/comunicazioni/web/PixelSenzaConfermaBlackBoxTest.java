package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.LocalDate;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.WebApplicationContext;

import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi.Account;

/*
G2 della #324 (US-262): il caricamento dell'immagine delle aperture non è una conferma di lettura (#56), qualunque sia
la modalità di conferma scelta dal Banco in /api/comunicazioni/lettura. I riscontri si leggono dalla rotta del Banco
prima e dopo i caricamenti; l'azione esplicita del destinatario è il controllo positivo.
*/
@Tag("US-262")
@DisplayName("US-262 · G2 · L'immagine delle aperture non registra la conferma di lettura")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = ApertureEmailHttp.POSTA_US262)
@Execution(ExecutionMode.SAME_THREAD)
class PixelSenzaConfermaBlackBoxTest extends BlackBoxPostgresTest {

    private static final int CARICAMENTI = 4;

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private PostaDiProvaAvvisi posta;

    @Autowired
    private OrologioDiProva orologio;

    private ApertureEmailHttp aperture;
    private Account banco;
    private boolean letturaIniziale;

    @BeforeEach
    void prepara() throws Exception {
        aperture = new ApertureEmailHttp(web, scenario, posta, orologio);
        banco = scenario.banco();
        letturaIniziale = aperture.letturaAllApertura(banco);
    }

    /** La modalità di conferma è globale: torna quella letta all'inizio. */
    @AfterEach
    void ripristina() throws Exception {
        if (aperture.letturaAllApertura(banco) != letturaIniziale) {
            aperture.lettura(banco, letturaIniziale);
        }
        posta.ripristinaTutti();
    }

    @ParameterizedTest(name = "G2 · conferma all''apertura = {0}: i caricamenti dell''immagine lasciano i riscontri"
            + " invariati, la conferma esplicita li cambia")
    @ValueSource(booleans = {false, true})
    void pixelNonConferma(boolean confermaAllApertura) throws Exception {
        aperture.lettura(banco, confermaAllApertura);
        LocalDate mese = aperture.riservaMese();
        List<Account> gruppo = aperture.misurabili(ApertureEmailHttp.SOGLIA + 1);
        UUID comunicazione = aperture.invia(banco, gruppo, "COMUNICAZIONE");
        aperture.attendiEmail(gruppo, 1);
        String codice = aperture.codiceComune(gruppo, 1);

        List<Map<String, Object>> prima = riscontri(comunicazione);
        assertThat(prima).hasSize(gruppo.size()).allSatisfy(r -> assertThat(r.get("confermataIl")).isNull());

        for (int i = 0; i < CARICAMENTI; i++) {
            aperture.pixel(codice);
        }

        // I caricamenti sono andati a segno: il riepilogo del mese riservato li conta tutti.
        assertThat(aperture.gruppoPresente(banco, mese, "COMUNICAZIONE"))
                .containsEntry("invii", gruppo.size()).containsEntry("aperture", CARICAMENTI);
        assertThat(riscontri(comunicazione)).as("riscontri dopo %d caricamenti dell'immagine", CARICAMENTI)
                .isEqualTo(prima);

        // Controllo positivo: la conferma esplicita del destinatario compare subito nei riscontri.
        Account lettore = gruppo.getFirst();
        ApertureEmailHttp.json(aperture.api(lettore, post("/api/comunicazioni/{id}/ricezione", comunicazione)), 200);
        List<Map<String, Object>> dopoConferma = riscontri(comunicazione);
        assertThat(dopoConferma).filteredOn(r -> lettore.id().toString().equals(r.get("destinatarioId")))
                .singleElement().satisfies(r -> assertThat(r.get("confermataIl")).isNotNull());
        assertThat(dopoConferma).filteredOn(r -> r.get("confermataIl") != null).hasSize(1);
    }

    private List<Map<String, Object>> riscontri(UUID comunicazione) throws Exception {
        return ApertureEmailHttp.elenco(aperture.api(banco, get("/api/comunicazioni/{id}/riscontri", comunicazione)),
                200);
    }
}
