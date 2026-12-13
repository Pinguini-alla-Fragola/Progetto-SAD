package it.unina.picus.rendicontazione.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import it.unina.picus.rendicontazione.applicazione.CalendarioMonitoraggioDiProva;
import it.unina.picus.rendicontazione.applicazione.LimiteEsportazioni;
import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;
import it.unina.picus.rendicontazione.comune.Ruolo;
import it.unina.picus.rendicontazione.comune.UtenzeDiProva;
import it.unina.picus.rendicontazione.dominio.Trimestre;
import tools.jackson.databind.json.JsonMapper;

/**
 * Le sole differenze ammesse rispetto alle API del monolite: anagrafica non disponibile nel modulo, 503 all'invio con
 * Utenze irraggiungibile, 409 con la scheda registrata, rettifica ripetuta, limite delle esportazioni parallele e stato
 * della verifica di completezza nel riepilogo del Banco.
 */
@IntegrazioneServizio
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@DisplayName("Differenze ammesse delle API della rendicontazione rispetto al monolite")
class DifferenzeAmmesseIntegrazioneTest {

    private static final String SCHEDE = "/api/monitoraggio/schede";
    private static final String TRIMESTRE = "/api/monitoraggio/trimestri/2026/2";
    private static final String ANAGRAFICA_NON_DISPONIBILE =
            "I dati anagrafici non sono disponibili in questo momento: riprova tra qualche minuto.";
    private static final String TROPPE_ESPORTAZIONI = "Troppe esportazioni in corso: riprova tra qualche secondo.";
    private static final String SCHEDA_OPERATORE = """
            {"inquadramento":{"luogoNascita":"Napoli","dataNascita":"1985-08-01",
            "contratto":"PART_TIME_INDETERMINATO","livello":"D1","costoOrario":18.4},
            "figure":[{"figura":"6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001","ore":126.5}],
            "attivita":{"nuclei":{"incontrati":%d,"serviziPubblici":9,"serviziPrivati":3},
            "destinatari":{"donne":31,"uomini":27},"eta":{"minori":12,"da18a29":9,"da30a64":29,"da65":8},
            "diCui":{"disabilita":4,"paesiTerzi":6,"stranieriMinoranze":9,"senzaDimora":2}}}""";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;
    @Autowired
    private LimiteEsportazioni limite;
    @Autowired
    private CircuitBreaker circuitoUtenze;
    @Autowired
    private JsonMapper json;

    private CompilatoriDiProva dati;
    private UUID banco;
    private UUID marco;
    private UUID opt;

    @BeforeEach
    void prepara() {
        calendario.dopo(2026, 2);
        dati = new CompilatoriDiProva(jdbc);
        dati.svuota();
        banco = dati.banco();
        marco = dati.operatore("Marco", "Esposito", "INTERNO_BANCO", "SPSMRC85M01F839K");
        opt = dati.opt("OPT Aurora", "S-AURORA");
    }

    @AfterEach
    void ripristina() {
        calendario.ripristina();
        dati.svuota();
        circuitoUtenze.reset();
    }

    @Test
    @DisplayName("Il modulo dice sempre se l'anagrafica è disponibile; con Utenze giù risponde 200 senza anagrafica")
    void moduloSenzaAnagrafica() throws Exception {
        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anagrafica.cognome").value("Esposito"))
                .andExpect(jsonPath("$.anagraficaDisponibile").value(true));
        come(opt, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anagrafica").value(nullValue()))
                .andExpect(jsonPath("$.anagraficaDisponibile").value(true));

        UtenzeDiProva.giu();
        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("OPERATORE"))
                .andExpect(jsonPath("$.anagrafica").value(nullValue()))
                .andExpect(jsonPath("$.anagraficaDisponibile").value(false));
    }

    @Test
    @DisplayName("Con Utenze giù l'operatore non invia: 503 con Retry-After 60 e nessuna scheda; l'OPT invia")
    void invioSenzaAnagrafica() throws Exception {
        UtenzeDiProva.giu();

        come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"), SCHEDA_OPERATORE.formatted(24)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.messaggio").value(ANAGRAFICA_NON_DISPONIBILE));
        assertThat(jdbc.queryForObject("select count(*) from schede", Integer.class)).isZero();

        come(opt, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"), conteggi(4)))
                .andExpect(status().isCreated());

        UtenzeDiProva.riparata();
        circuitoUtenze.reset();
        come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"), SCHEDA_OPERATORE.formatted(24)))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Un secondo invio dello stesso trimestre riceve 409 con la scheda registrata, come la legge GET")
    void secondoInvioConSchedaRegistrata() throws Exception {
        String prima = come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"),
                SCHEDA_OPERATORE.formatted(24))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(prima, "$.id");

        String conflitto = come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"),
                SCHEDA_OPERATORE.formatted(25)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codice").value("CONFLICT"))
                .andExpect(jsonPath("$.messaggio").isString())
                .andExpect(jsonPath("$.schedaRegistrata.id").value(id))
                .andReturn().getResponse().getContentAsString();
        String letta = come(marco, get(SCHEDE + "/" + id)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(json.readTree(conflitto).get("schedaRegistrata")).isEqualTo(json.readTree(letta));
        assertThat(jdbc.queryForObject("select count(*) from schede", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("Una rettifica ripetuta con gli stessi dati risponde 200 con la scheda in vigore; con dati diversi 409 "
            + "con la scheda registrata")
    void rettificaRipetuta() throws Exception {
        UUID scheda = invia(opt, conteggi(4));
        jdbc.update("update finestre_rettifica set correzioni_abilitate = true where tipo = 'OPT'");

        come(opt, json(put(SCHEDE + "/" + scheda).param("versione", "1"), conteggi(7)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versione").value(2));
        String inVigore = come(opt, get(SCHEDE + "/" + scheda)).andReturn().getResponse().getContentAsString();
        String ripetuta = come(opt, json(put(SCHEDE + "/" + scheda).param("versione", "1"), conteggi(7)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versione").value(2))
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(ripetuta)).isEqualTo(json.readTree(inVigore));

        come(opt, json(put(SCHEDE + "/" + scheda).param("versione", "1"), conteggi(9)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.schedaRegistrata.versione").value(2))
                .andExpect(jsonPath("$.schedaRegistrata.attivita.nuclei.incontrati").value(7));
        assertThat(jdbc.queryForObject("select numero_versione from schede where id = ?", Integer.class, scheda))
                .isEqualTo(2);

        // Chiuse le rettifiche, la ripetizione di una rettifica già entrata conferma ancora la scheda in vigore;
        // una rettifica nuova no.
        jdbc.update("update finestre_rettifica set correzioni_abilitate = false where tipo = 'OPT'");
        come(opt, json(put(SCHEDE + "/" + scheda).param("versione", "1"), conteggi(7)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versione").value(2));
        come(opt, json(put(SCHEDE + "/" + scheda).param("versione", "2"), conteggi(9)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value(containsString("i conteggi inviati restano com'erano")));
    }

    @Test
    @DisplayName("Al massimo due esportazioni insieme: la terza riceve 503 con Retry-After 10, poi si riparte")
    void limiteDelleEsportazioni() throws Exception {
        UUID scheda = invia(opt, conteggi(4));
        IdentitaAutenticata attore = new IdentitaAutenticata(banco, Ruolo.BANCO);
        CountDownLatch dentro = new CountDownLatch(2);
        CountDownLatch libera = new CountDownLatch(1);
        try (ExecutorService esecutore = Executors.newFixedThreadPool(2)) {
            List<Future<?>> inCorso = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                inCorso.add(esecutore.submit(() -> {
                    limite.zip(attore, new Trimestre(2026, 2), (nome, tipo) -> {
                        dentro.countDown();
                        try {
                            libera.await(30, TimeUnit.SECONDS);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        }
                        return OutputStream.nullOutputStream();
                    });
                    return null;
                }));
            }
            assertThat(dentro.await(30, TimeUnit.SECONDS)).as("due esportazioni in corso").isTrue();

            for (MockHttpServletRequestBuilder esportazione : List.of(get(TRIMESTRE + "/totali.xlsx"),
                    get(TRIMESTRE + "/schede.zip"), get(SCHEDE + "/" + scheda + "/excel"))) {
                come(banco, esportazione)
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(header().string("Retry-After", "10"))
                        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                        .andExpect(jsonPath("$.messaggio").value(TROPPE_ESPORTAZIONI));
            }
            come(banco, get(TRIMESTRE)).andExpect(status().isOk());

            libera.countDown();
            for (Future<?> esportazione : inCorso) {
                esportazione.get(30, TimeUnit.SECONDS);
            }
        }
        come(banco, get(TRIMESTRE + "/totali.xlsx")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Lo zip del trimestre esce in streaming con le stesse intestazioni e lo stesso contenuto a ogni "
            + "download")
    void zipRipetibile() throws Exception {
        invia(marco, SCHEDA_OPERATORE.formatted(24));
        invia(opt, conteggi(4));

        byte[] primo = come(banco, get(TRIMESTRE + "/schede.zip"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/zip"))
                .andExpect(header().string("Content-Disposition", containsString("Schede%202026%20T2.zip")))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andReturn().getResponse().getContentAsByteArray();
        byte[] secondo = come(banco, get(TRIMESTRE + "/schede.zip")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(secondo).isEqualTo(primo);
        come(marco, get(TRIMESTRE + "/schede.zip")).andExpect(status().isForbidden()).andExpect(content().string(""));
    }

    @Test
    @DisplayName("Il riepilogo del Banco dice se i numeri degli operatori vengono da una verifica confermata da Utenze")
    void verificaCompletezzaNelRiepilogo() throws Exception {
        come(banco, get(TRIMESTRE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.verificaCompletezza").value("IN_ATTESA"));

        jdbc.update("""
                insert into completezza_trimestri (anno, trimestre, stato, attesi, ricevuti, progressivo, verificato_il)
                values (2026, 2, 'INCOMPLETO', 3, 0, 0, now())
                """);
        come(banco, get(TRIMESTRE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.operatori.attese").value(3))
                .andExpect(jsonPath("$.verificaCompletezza").value("VERIFICATA"));

        jdbc.update("update completezza_trimestri set stato = 'IN_ATTESA_DI_VERIFICA' where anno = 2026 and trimestre = 2");
        come(banco, get(TRIMESTRE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.operatori.attese").value(1))
                .andExpect(jsonPath("$.verificaCompletezza").value("IN_ATTESA"));
    }

    private UUID invia(UUID autore, String corpo) throws Exception {
        String risposta = come(autore, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"), corpo))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(risposta, "$.id"));
    }

    private static String conteggi(int incontrati) {
        return """
                {"attivita":{"nuclei":{"incontrati":%d,"serviziPubblici":1,"serviziPrivati":0},
                "destinatari":{"donne":2,"uomini":1},"eta":{"minori":1,"da18a29":1,"da30a64":1,"da65":0},
                "diCui":{"disabilita":0,"paesiTerzi":1,"stranieriMinoranze":0,"senzaDimora":0}}}
                """.formatted(incontrati);
    }

    private ResultActions come(UUID attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        return mvc.perform(richiesta.with(dati.token(attore)));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder richiesta, String corpo) {
        return richiesta.contentType(MediaType.APPLICATION_JSON).content(corpo);
    }
}
