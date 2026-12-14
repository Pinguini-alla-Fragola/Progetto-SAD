package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.WebApplicationContext;

import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi.Account;

/*
G6 della #324 (US-262): riepilogo del Banco via GET /api/comunicazioni/aperture-email, per comunicazioni e
promemoria, entrambi con una rotta d'invio (POST /api/comunicazioni con genere). Nel mese riservato alla prova: una
campagna con immagine e 9 invii riusciti (il decimo destinatario è rifiutato dalla posta di prova) dà
DATI_INSUFFICIENTI senza numeri; una seconda campagna con 10 invii riusciti dà DISPONIBILE con zero aperture; 12
caricamenti, anche concorrenti, danno 10 invii e 12 aperture. Il riepilogo non ha campi individuali.
*/
@Tag("US-262")
@DisplayName("US-262 · G6 · Riepilogo delle aperture per il Banco")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = ApertureEmailHttp.POSTA_US262)
@Execution(ExecutionMode.SAME_THREAD)
class RiepilogoApertureBlackBoxTest extends BlackBoxPostgresTest {

    private static final int CARICAMENTI = 12;
    private static final Set<String> CAMPI_GRUPPO = Set.of("mese", "genere", "stato", "invii", "aperture");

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

    @ParameterizedTest(name = "G6 · {0}: 9 invii riusciti → DATI_INSUFFICIENTI senza numeri; 10 → DISPONIBILE con 0;"
            + " 12 caricamenti concorrenti → 10 invii e 12 aperture; nessun campo individuale")
    @ValueSource(strings = {"COMUNICAZIONE", "PROMEMORIA"})
    void riepilogo(String genere) throws Exception {
        LocalDate mese = aperture.riservaMese();

        // Campagna sotto soglia d'invii: 10 misurabili alla preparazione, uno rifiutato dalla posta.
        List<Account> pochi = aperture.misurabili(ApertureEmailHttp.SOGLIA);
        Account rifiutato = pochi.getLast();
        posta.guastoPer(rifiutato.email());
        aperture.invia(banco, pochi, genere);
        List<Account> consegnati = pochi.subList(0, pochi.size() - 1);
        aperture.attendiEmail(consegnati, 1);
        assertThat(posta.rifiutatePer(rifiutato.email())).as("tentativo rifiutato dalla posta").isPositive();
        String codicePochi = aperture.codiceComune(consegnati, 1);

        Map<String, Object> nove = aperture.gruppoPresente(banco, mese, genere);
        assertThat(nove).as("9 invii riusciti").containsEntry("stato", "DATI_INSUFFICIENTI")
                .doesNotContainKeys("invii", "aperture");
        aperture.pixel(codicePochi);
        assertThat(aperture.gruppoPresente(banco, mese, genere)).as("caricamenti sotto soglia non contano")
                .isEqualTo(nove);

        // Campagna con 10 invii riusciti, ancora senza caricamenti.
        List<Account> dieci = aperture.misurabili(ApertureEmailHttp.SOGLIA);
        aperture.invia(banco, dieci, genere);
        aperture.attendiEmail(dieci, 1);
        String codice = aperture.codiceComune(dieci, 1);
        assertThat(codice).isNotEqualTo(codicePochi);
        assertThat(aperture.gruppoPresente(banco, mese, genere)).as("10 invii riusciti, nessun caricamento")
                .containsEntry("stato", "DISPONIBILE").containsEntry("invii", 10).containsEntry("aperture", 0);

        caricaInsieme(codice, CARICAMENTI);

        Map<String, Object> riepilogo = aperture.riepilogo(banco);
        assertThat(ApertureEmailHttp.gruppo(riepilogo, mese, genere)).get().as("dopo 12 caricamenti concorrenti")
                .isEqualTo(Map.of("mese", mese.toString().substring(0, 7), "genere", genere, "stato", "DISPONIBILE",
                        "invii", 10, "aperture", CARICAMENTI));

        // Nessun campo individuale: solo totali per mese e genere, nessun codice né account nel corpo.
        assertThat(riepilogo.keySet()).containsExactlyInAnyOrder("misurazioneAttiva", "gruppi");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> gruppi = (List<Map<String, Object>>) riepilogo.get("gruppi");
        assertThat(gruppi).allSatisfy(g -> assertThat(CAMPI_GRUPPO).containsAll(g.keySet()));
        String corpo = aperture.api(banco, get(ApertureEmailHttp.RIEPILOGO)).getContentAsString(StandardCharsets.UTF_8);
        List<String> individuali = new ArrayList<>(List.of(codice, codicePochi, banco.id().toString()));
        for (Account account : pochi) {
            individuali.add(account.id().toString());
            individuali.add(account.email());
        }
        for (Account account : dieci) {
            individuali.add(account.id().toString());
            individuali.add(account.email());
        }
        assertThat(individuali).allSatisfy(valore -> assertThat(corpo).doesNotContain(valore));
    }

    /** Caricamenti dell'immagine lanciati insieme da più thread, come più programmi di posta. */
    private void caricaInsieme(String codice, int quanti) throws Exception {
        ExecutorService esecutore = Executors.newFixedThreadPool(quanti);
        try {
            CountDownLatch via = new CountDownLatch(1);
            List<Callable<MockHttpServletResponse>> caricamenti = new ArrayList<>();
            for (int i = 0; i < quanti; i++) {
                caricamenti.add(() -> {
                    via.await();
                    return aperture.pixel(codice);
                });
            }
            List<Future<MockHttpServletResponse>> esiti = new ArrayList<>();
            for (Callable<MockHttpServletResponse> caricamento : caricamenti) {
                esiti.add(esecutore.submit(caricamento));
            }
            via.countDown();
            for (Future<MockHttpServletResponse> esito : esiti) {
                assertThat(esito.get(30, TimeUnit.SECONDS).getStatus()).isEqualTo(200);
            }
        } finally {
            esecutore.shutdownNow();
        }
    }
}
