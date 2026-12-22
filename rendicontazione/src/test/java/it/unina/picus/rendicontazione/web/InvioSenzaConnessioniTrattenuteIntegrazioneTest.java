package it.unina.picus.rendicontazione.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.zaxxer.hikari.HikariDataSource;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import it.unina.picus.rendicontazione.applicazione.CalendarioMonitoraggioDiProva;
import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;

/**
 * Le chiamate a Utenze non tengono occupata una connessione al database: con un pool di due connessioni molti operatori
 * inviano insieme la scheda e la completezza è verificata prima delle risposte.
 */
@IntegrazioneServizio
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=2")
@DisplayName("Invio della scheda senza trattenere connessioni durante le chiamate a Utenze")
class InvioSenzaConnessioniTrattenuteIntegrazioneTest {

    private static final int OPERATORI = 10;
    private static final String SCHEDE = "/api/monitoraggio/schede";
    private static final String SCHEDA = """
            {"inquadramento":{"luogoNascita":"Napoli","dataNascita":"1985-08-01",
            "contratto":"PART_TIME_INDETERMINATO","livello":"D1","costoOrario":18.4},
            "figure":[{"figura":"6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001","ore":10}],
            "attivita":{"nuclei":{"incontrati":1,"serviziPubblici":0,"serviziPrivati":0},
            "destinatari":{"donne":1,"uomini":0},"eta":{"minori":0,"da18a29":1,"da30a64":0,"da65":0},
            "diCui":{"disabilita":0,"paesiTerzi":0,"stranieriMinoranze":0,"senzaDimora":0}}}""";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private HikariDataSource pool;
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;
    @Autowired
    private CircuitBreaker circuitoUtenze;

    /** Connessioni occupate alla risposta di ogni chiamata a Utenze, prima che il chiamante prosegua. */
    private final Queue<Integer> occupate = new ConcurrentLinkedQueue<>();
    private CompilatoriDiProva dati;

    @BeforeEach
    void prepara() {
        calendario.dopo(2026, 2);
        dati = new CompilatoriDiProva(jdbc);
        dati.svuota();
        circuitoUtenze.reset();
        circuitoUtenze.getEventPublisher()
                .onSuccess(evento -> occupate.add(pool.getHikariPoolMXBean().getActiveConnections()));
    }

    @AfterEach
    void ripristina() {
        calendario.ripristina();
        dati.svuota();
        circuitoUtenze.reset();
    }

    @Test
    @DisplayName("Modulo e invio: nessuna connessione occupata mentre Utenze risponde")
    void nessunaConnessioneDuranteLeChiamate() throws Exception {
        UUID marco = dati.operatore("Marco", "Esposito", "INTERNO_BANCO", "SPSMRC85M01F839K");
        occupate.clear();

        mvc.perform(get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "2")
                .with(dati.token(marco))).andExpect(status().isOk());
        assertThat(occupate).as("anagrafica del modulo").containsExactly(0);

        assertThat(invia(marco)).isEqualTo(201);
        assertThat(occupate).as("poi anagrafica e operatori attivi dell'invio").containsExactly(0, 0, 0);
    }

    @Test
    @DisplayName("Dieci operatori insieme con due connessioni: tutti 201 e trimestre verificato")
    void inviiInsieme() throws Exception {
        List<UUID> operatori = new ArrayList<>();
        for (int i = 0; i < OPERATORI; i++) {
            operatori.add(dati.operatore("Nome" + i, "Cognome" + i, "INTERNO_BANCO", "SPSMRC85M%02dF839K".formatted(i)));
        }
        CountDownLatch via = new CountDownLatch(1);
        List<Integer> esiti = new ArrayList<>();
        try (ExecutorService esecutore = Executors.newFixedThreadPool(OPERATORI)) {
            List<Future<Integer>> invii = operatori.stream().map(operatore -> esecutore.submit(() -> {
                via.await();
                return invia(operatore);
            })).toList();
            via.countDown();
            for (Future<Integer> invio : invii) {
                esiti.add(invio.get());
            }
        }

        assertThat(esiti).hasSize(OPERATORI).containsOnly(201);
        assertThat(jdbc.queryForObject("select stato from completezza_trimestri where anno = 2026 and trimestre = 2",
                String.class)).isEqualTo("COMPLETO");
    }

    private int invia(UUID operatore) throws Exception {
        return mvc.perform(post(SCHEDE).param("anno", "2026").param("trimestre", "2").with(dati.token(operatore))
                .contentType(MediaType.APPLICATION_JSON).content(SCHEDA)).andReturn().getResponse().getStatus();
    }
}
