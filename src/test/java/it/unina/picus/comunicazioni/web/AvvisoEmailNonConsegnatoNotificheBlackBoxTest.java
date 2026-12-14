package it.unina.picus.comunicazioni.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.comunicazioni.interno.applicazione.AvvisiEmailComunicazioni;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.Capacita;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.ClientHttp.Csrf;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * Test black box della #385 sul caso escluso «avviso email non consegnato» della User Story #382 (criterio di
 * completamento 2 della #385).
 *
 * Fonti. Per la #382 l'esito dell'avviso email resta nella pagina della comunicazione e non diventa una notifica;
 * per la #261 l'avviso non consegnato arriva allo stato NON_RIUSCITO dopo cinque tentativi. Il test fissa il
 * comportamento: anche quando la consegna fallisce fino all'ultimo tentativo, nessun account riceve notifiche nuove,
 * con nessun tipo, e il contatore del Banco non cambia.
 *
 * Confine esterno. Come la suite della #261 (AvvisiEmailComunicazioniBlackBoxTest), il server di posta è
 * sostituito da PostaDiProvaAvvisi, che rifiuta i messaggi per l'indirizzo guasto, e le attese fra i tentativi si
 * attraversano facendo avanzare OrologioDiProva. Il controllo periodico della coda è ridotto a un secondo. Il
 * contesto si chiude a fine classe, così il suo lavoro periodico non tratta gli avvisi delle suite successive.
 *
 * Approccio. Account nuovi (ScenarioAccessi), comunicazione, avvisi e notifiche solo dalle rotte HTTP con login
 * reale e token CSRF (ClientHttp). Le notifiche di tutti gli account della prova si fotografano subito dopo l'invio
 * e si confrontano dopo l'esaurimento dei tentativi e per tutta una finestra di tre cicli del lavoro periodico.
 *
 * Esecuzione: tag blackbox, US-382 e task-385; richiede Docker attivo per PostgreSQL 17.
 */
@Tag("US-382")
@Tag("task-385")
@DisplayName("#385 Black box: l'avviso email non consegnato non è una notifica (US #382)")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = {
    "spring.mail.host=posta.picus.test",
    "picus.comunicazioni.avvisi-email.intervallo=PT1S"})
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class AvvisoEmailNonConsegnatoNotificheBlackBoxTest extends BlackBoxPostgresTest {

    /** Attesa massima dell'esito asincrono di una spedizione. */
    private static final Duration ENTRO = Duration.ofSeconds(15);
    /** Intervallo fra due letture durante l'attesa. */
    private static final Duration PASSO = Duration.ofMillis(100);
    /** Finestra in cui le notifiche devono restare invariate: tre cicli del lavoro periodico. */
    private static final Duration FINESTRA_STABILE = Duration.ofSeconds(3);
    /** Tentativi automatici di un giro, dal contratto della #261. */
    private static final int TENTATIVI_MASSIMI = 5;
    /** Avanzamento dell'orologio di prova: supera l'attesa più lunga fra due tentativi (8 minuti). */
    private static final Duration OLTRE_L_ATTESA_PIU_LUNGA = Duration.ofMinutes(8).plusSeconds(5);
    /** Dopo un avanzamento senza progressi l'orologio avanza di nuovo: più di un ciclo del lavoro periodico. */
    private static final Duration RIAVANZA_DOPO = Duration.ofSeconds(3);

    private static final String INVIO = "/api/comunicazioni";
    private static final String AVVISI = "/api/comunicazioni/{id}/avvisi-email";
    private static final String NOTIFICHE = "/api/notifiche";
    private static final String NON_LETTE = "/api/notifiche/non-lette";

    @Autowired
    private WebApplicationContext web;
    @Autowired
    private PostaDiProvaAvvisi posta;
    @Autowired
    private OrologioDiProva orologio;

    private ClientHttp http;
    private final Map<UUID, MockHttpSession> sessioni = new HashMap<>();
    private final Map<UUID, Csrf> token = new HashMap<>();

    @BeforeEach
    void preparaClient() {
        http = new ClientHttp(web);
        sessioni.clear();
        token.clear();
    }

    @AfterEach
    void ripristinaPosta() {
        posta.ripristinaTutti();
    }

    @Test
    @DisplayName("ESC Avviso email arrivato a NON_RIUSCITO: nessuna notifica nuova a nessun account, contatore del "
        + "Banco invariato")
    void avvisoNonConsegnatoSenzaNotifiche() throws Exception {
        scenario.capacita(Capacita.AVVISI_EMAIL_COMUNICAZIONI, AvvisiEmailComunicazioni.class);
        Account banco = scenario.banco();
        Account guasto = scenario.optRichiedente();
        Account riuscito = scenario.operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        Account optEstranea = scenario.optRichiedente();
        Account operatoreEstraneo = scenario.operatore(TipoErogatore.INTERNO_BANCO);
        List<Account> tutti = List.of(banco, guasto, riuscito, optEstranea, operatoreEstraneo);
        posta.guastoPer(guasto.email());

        UUID comunicazione = invia(banco, List.of(guasto, riuscito));
        Map<UUID, Set<String>> notifichePrima = notifiche(tutti);
        Map<UUID, Long> nonLettePrima = nonLette(tutti);

        // all'invio la notifica arriva ai soli destinatari scelti, anche a quello che l'email non raggiungerà
        assertEquals(1, notifichePrima.get(guasto.id()).size(), "notifica della comunicazione al destinatario guasto");
        assertEquals(1, notifichePrima.get(riuscito.id()).size(), "notifica della comunicazione al destinatario");
        assertEquals(Set.of(), notifichePrima.get(banco.id()), "nessuna notifica al Banco che invia");
        assertEquals(0L, nonLettePrima.get(banco.id()));

        List<Map<String, Object>> esauriti = esaurisciTentativi(banco, comunicazione, guasto, riuscito);
        assertEquals("NON_RIUSCITO", statoDi(esauriti, guasto));
        assertEquals("INVIATO", statoDi(esauriti, riuscito));

        restaUguale(() -> notifiche(tutti), notifichePrima, "nessuna notifica nuova dopo la consegna non riuscita");
        restaUguale(() -> nonLette(tutti), nonLettePrima, "contatori invariati dopo la consegna non riuscita");
        assertEquals(0L, nonLette(List.of(banco)).get(banco.id()), "il contatore del Banco resta a zero");
    }

    // ------------------------------------------------------------------ passi della prova

    private UUID invia(Account banco, List<Account> gruppo) throws Exception {
        String ids = gruppo.stream().map(account -> "\"" + account.id() + "\"").collect(Collectors.joining(","));
        String corpo = "{\"titolo\":\"Oggetto riservato\",\"contenuto\":\"Testo riservato\","
            + "\"destinatariTipo\":\"GRUPPO_OPT_E_OPERATORI\",\"gruppo\":[" + ids + "]}";
        MockHttpServletResponse risposta = api(banco, post(INVIO).contentType(MediaType.APPLICATION_JSON)
            .content(corpo));
        return UUID.fromString((String) json(risposta, 201).get("id"));
    }

    /** Identificativi delle notifiche di ogni account, di ogni tipo e stato di lettura. */
    private Map<UUID, Set<String>> notifiche(List<Account> account) throws Exception {
        Map<UUID, Set<String>> perAccount = new LinkedHashMap<>();
        for (Account uno : account) {
            String corpo = api(uno, get(NOTIFICHE).param("dimensione", "100")).getContentAsString(StandardCharsets.UTF_8);
            List<String> ids = JsonPath.read(corpo, "$.elementi[*].id");
            perAccount.put(uno.id(), Set.copyOf(ids));
        }
        return perAccount;
    }

    private Map<UUID, Long> nonLette(List<Account> account) throws Exception {
        Map<UUID, Long> perAccount = new LinkedHashMap<>();
        for (Account uno : account) {
            perAccount.put(uno.id(), ((Number) json(api(uno, get(NON_LETTE)), 200).get("nonLette")).longValue());
        }
        return perAccount;
    }

    private List<Map<String, Object>> avvisi(Account banco, UUID id) throws Exception {
        MockHttpServletResponse risposta = api(banco, get(AVVISI, id));
        String corpo = risposta.getContentAsString(StandardCharsets.UTF_8);
        assertEquals(200, risposta.getStatus(), () -> "avvisi email non leggibili dal Banco: " + corpo);
        return JsonPath.read(corpo, "$");
    }

    private List<Map<String, Object>> attendiAvvisi(Account banco, UUID id,
                                                    Predicate<List<Map<String, Object>>> condizione) throws Exception {
        long fine = System.nanoTime() + ENTRO.toNanos();
        List<Map<String, Object>> ultimi = avvisi(banco, id);
        while (!condizione.test(ultimi)) {
            if (System.nanoTime() > fine) {
                fail("avvisi email non arrivati allo stato atteso entro " + ENTRO + ": " + ultimi);
            }
            Thread.sleep(PASSO.toMillis());
            ultimi = avvisi(banco, id);
        }
        return ultimi;
    }

    /**
     * Porta l'avviso del destinatario guasto fino a NON_RIUSCITO, come la suite della #261: dopo ogni tentativo
     * registrato fa avanzare l'orologio oltre l'attesa e aspetta il tentativo successivo.
     */
    private List<Map<String, Object>> esaurisciTentativi(Account banco, UUID id, Account guasto, Account riuscito)
        throws Exception {
        List<Map<String, Object>> avvisi = attendiAvvisi(banco, id, elenco -> elenco.size() == 2
            && "INVIATO".equals(statoDi(elenco, riuscito)) && tentativoRegistrato(elenco, guasto, 1));
        for (int tentativo = 2; tentativo <= TENTATIVI_MASSIMI; tentativo++) {
            int atteso = tentativo;
            avvisi = attendiAvanzando(banco, id, elenco -> tentativoRegistrato(elenco, guasto, atteso));
        }
        return avvisi;
    }

    private boolean tentativoRegistrato(List<Map<String, Object>> avvisi, Account guasto, int tentativo) {
        String stato = tentativo == TENTATIVI_MASSIMI ? "NON_RIUSCITO" : "IN_CODA";
        return tentativiDi(avvisi, guasto) == tentativo && stato.equals(statoDi(avvisi, guasto))
            && posta.rifiutatePer(guasto.email()) == tentativo;
    }

    private List<Map<String, Object>> attendiAvanzando(Account banco, UUID id,
                                                       Predicate<List<Map<String, Object>>> condizione) throws Exception {
        long fine = System.nanoTime() + ENTRO.toNanos();
        long prossimoAvanzamento = 0;
        List<Map<String, Object>> ultimi = avvisi(banco, id);
        while (!condizione.test(ultimi)) {
            if (System.nanoTime() > fine) {
                fail("tentativo non registrato entro " + ENTRO + ": " + ultimi);
            }
            if (System.nanoTime() >= prossimoAvanzamento) {
                orologio.avanza(OLTRE_L_ATTESA_PIU_LUNGA);
                prossimoAvanzamento = System.nanoTime() + RIAVANZA_DOPO.toNanos();
            }
            Thread.sleep(PASSO.toMillis());
            ultimi = avvisi(banco, id);
        }
        return ultimi;
    }

    private static String statoDi(List<Map<String, Object>> avvisi, Account account) {
        return avvisi.stream().filter(avviso -> account.id().toString().equals(avviso.get("destinatarioId")))
            .map(avviso -> (String) avviso.get("stato")).findFirst().orElse(null);
    }

    private static int tentativiDi(List<Map<String, Object>> avvisi, Account account) {
        return avvisi.stream().filter(avviso -> account.id().toString().equals(avviso.get("destinatarioId")))
            .map(avviso -> ((Number) avviso.get("tentativi")).intValue()).findFirst().orElse(0);
    }

    @FunctionalInterface
    private interface Lettura<T> {
        T leggi() throws Exception;
    }

    /** Verifica che il valore resti uguale per tutta la finestra: fallisce appena cambia. */
    private static <T> void restaUguale(Lettura<T> lettura, T atteso, String messaggio) throws Exception {
        long fine = System.nanoTime() + FINESTRA_STABILE.toNanos();
        do {
            assertEquals(atteso, lettura.leggi(), messaggio);
            Thread.sleep(PASSO.toMillis());
        } while (System.nanoTime() < fine);
        assertEquals(atteso, lettura.leggi(), messaggio);
    }

    private static Map<String, Object> json(MockHttpServletResponse risposta, int stato) throws Exception {
        String corpo = risposta.getContentAsString(StandardCharsets.UTF_8);
        assertEquals(stato, risposta.getStatus(), () -> "stato inatteso, corpo: " + corpo);
        return JsonPath.read(corpo, "$");
    }

    /** Richiesta API con la sessione dell'account e, per i comandi, il suo token CSRF. */
    private MockHttpServletResponse api(Account attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        richiesta.accept(MediaType.APPLICATION_JSON);
        MockHttpSession sessione = sessioni.get(attore.id());
        if (sessione == null) {
            sessione = http.accedi(attore);
            sessioni.put(attore.id(), sessione);
        }
        Csrf csrf = token.get(attore.id());
        if (csrf == null) {
            csrf = http.csrf(sessione);
            token.put(attore.id(), csrf);
        }
        return http.esegui(richiesta.session(sessione).header(csrf.header(), csrf.token()));
    }
}
