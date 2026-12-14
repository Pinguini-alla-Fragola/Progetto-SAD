package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.comunicazioni.interno.applicazione.AvvisiEmailComunicazioni;
import it.unina.picus.comunicazioni.interno.applicazione.GiriAvvisiEmail;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.ClientHttp.Csrf;
import it.unina.picus.shared.DatiSintetici;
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
 * attraversano facendo avanzare OrologioDiProva. I giri del lavoro di consegna si eseguono in modo esplicito con
 * GiriAvvisiEmail, dopo aver atteso che non ci siano giri in corso. La configurazione è quella della suite della
 * #261, così le due classi usano lo stesso contesto.
 *
 * Approccio. Account nuovi (ScenarioAccessi), comunicazione, avvisi e notifiche solo dalle rotte HTTP con login
 * reale e token CSRF (ClientHttp). Le notifiche di tutti gli account della prova si fotografano subito dopo l'invio
 * e si confrontano dopo l'esaurimento dei tentativi e dopo altri tre giri del lavoro di consegna.
 *
 * Esecuzione: tag blackbox, US-382 e task-385; richiede Docker attivo per PostgreSQL 17.
 */
@Tag("US-382")
@Tag("task-385")
@DisplayName("#385 Black box: l'avviso email non consegnato non è una notifica (US #382)")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = "spring.mail.host=posta.picus.test")
@Execution(ExecutionMode.SAME_THREAD)
class AvvisoEmailNonConsegnatoNotificheBlackBoxTest extends BlackBoxPostgresTest {

    /**
     * Giri espliciti oltre a quello partito al commit prima di dichiarare mancato uno stato atteso: un giro si ferma
     * al primo rifiuto del server di posta.
     */
    private static final int GIRI_MASSIMI = 5;
    /** Giri espliciti dopo i quali notifiche e contatori devono essere ancora invariati. */
    private static final int GIRI_DI_VERIFICA = 3;
    /** Tentativi automatici di un giro, dal contratto della #261. */
    private static final int TENTATIVI_MASSIMI = 5;
    /** Avanzamento dell'orologio di prova: supera l'attesa più lunga fra due tentativi (8 minuti). */
    private static final Duration OLTRE_L_ATTESA_PIU_LUNGA = Duration.ofMinutes(8).plusSeconds(5);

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
    /** Sessione e token CSRF di ogni account, ottenuti al primo uso con il login reale. */
    private final Map<UUID, Accesso> accessi = new HashMap<>();

    private record Accesso(MockHttpSession sessione, Csrf csrf) {}

    @BeforeEach
    void preparaClient() {
        http = new ClientHttp(web);
        accessi.clear();
    }

    @AfterEach
    void ripristinaPosta() {
        posta.ripristinaTutti();
    }

    @Test
    @DisplayName("ESC Avviso email arrivato a NON_RIUSCITO: nessuna notifica nuova a nessun account, contatore del "
        + "Banco invariato")
    void avvisoNonConsegnatoSenzaNotifiche() throws Exception {
        scenario.contratto(AvvisiEmailComunicazioni.class);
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
        assertThat(notifichePrima.get(guasto.id())).as("notifica della comunicazione al destinatario guasto").hasSize(1);
        assertThat(notifichePrima.get(riuscito.id())).as("notifica della comunicazione al destinatario").hasSize(1);
        assertThat(notifichePrima.get(banco.id())).as("nessuna notifica al Banco che invia").isEmpty();
        assertThat(nonLettePrima.get(banco.id())).isZero();

        List<Map<String, Object>> esauriti = esaurisciTentativi(banco, comunicazione, guasto, riuscito);
        assertThat(statoDi(esauriti, guasto)).isEqualTo("NON_RIUSCITO");
        assertThat(statoDi(esauriti, riuscito)).isEqualTo("INVIATO");

        restaUguale(() -> notifiche(tutti), notifichePrima, "nessuna notifica nuova dopo la consegna non riuscita");
        restaUguale(() -> nonLette(tutti), nonLettePrima, "contatori invariati dopo la consegna non riuscita");
        assertThat(nonLette(List.of(banco)).get(banco.id())).as("il contatore del Banco resta a zero").isZero();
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
        assertThat(risposta.getStatus()).as("avvisi email non leggibili dal Banco: %s", corpo).isEqualTo(200);
        return JsonPath.read(corpo, "$");
    }

    /**
     * Aspetta la fine dei giri in corso, poi esegue giri espliciti del lavoro di consegna finché gli avvisi non
     * arrivano allo stato atteso, al più GIRI_MASSIMI. Senza avanzare l'orologio un giro tratta solo gli avvisi dovuti.
     */
    private List<Map<String, Object>> attendiAvvisi(Account banco, UUID id,
                                                    Predicate<List<Map<String, Object>>> condizione) throws Exception {
        DatiSintetici.attendiQuiete();
        List<Map<String, Object>> ultimi = avvisi(banco, id);
        for (int giri = 0; !condizione.test(ultimi); giri++) {
            assertThat(giri).as("avvisi email non arrivati allo stato atteso dopo %d giri: %s", GIRI_MASSIMI, ultimi)
                .isLessThan(GIRI_MASSIMI);
            GiriAvvisiEmail.esegui(web);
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

    /**
     * Fa avanzare l'orologio oltre l'attesa più lunga, a giri fermi, ed esegue i giri fino alla condizione: con i giri
     * fermi l'esito del tentativo precedente è già registrato, quindi l'avanzamento rende dovuto un solo tentativo.
     */
    private List<Map<String, Object>> attendiAvanzando(Account banco, UUID id,
                                                       Predicate<List<Map<String, Object>>> condizione) throws Exception {
        DatiSintetici.attendiQuiete();
        orologio.avanza(OLTRE_L_ATTESA_PIU_LUNGA);
        GiriAvvisiEmail.esegui(web);
        return attendiAvvisi(banco, id, condizione);
    }

    /** Avviso email del destinatario, vuoto se non c'è ancora. */
    private static Map<String, Object> avvisoDi(List<Map<String, Object>> avvisi, Account account) {
        return avvisi.stream().filter(avviso -> account.id().toString().equals(avviso.get("destinatarioId")))
            .findFirst().orElse(Map.of());
    }

    private static String statoDi(List<Map<String, Object>> avvisi, Account account) {
        return (String) avvisoDi(avvisi, account).get("stato");
    }

    private static int tentativiDi(List<Map<String, Object>> avvisi, Account account) {
        return ((Number) avvisoDi(avvisi, account).getOrDefault("tentativi", 0)).intValue();
    }

    @FunctionalInterface
    private interface Lettura<T> {
        T leggi() throws Exception;
    }

    /**
     * Verifica che il valore resti uguale dopo GIRI_DI_VERIFICA giri espliciti del lavoro di consegna, a giri in corso
     * finiti: fallisce appena cambia.
     */
    private <T> void restaUguale(Lettura<T> lettura, T atteso, String messaggio) throws Exception {
        assertThat(lettura.leggi()).as(messaggio).isEqualTo(atteso);
        DatiSintetici.attendiQuiete();
        for (int giro = 1; giro <= GIRI_DI_VERIFICA; giro++) {
            GiriAvvisiEmail.esegui(web);
            assertThat(lettura.leggi()).as("%s (giro %d)", messaggio, giro).isEqualTo(atteso);
        }
    }

    private static Map<String, Object> json(MockHttpServletResponse risposta, int stato) throws Exception {
        String corpo = risposta.getContentAsString(StandardCharsets.UTF_8);
        assertThat(risposta.getStatus()).as("stato inatteso, corpo: %s", corpo).isEqualTo(stato);
        return JsonPath.read(corpo, "$");
    }

    /** Richiesta API con la sessione dell'account e, per i comandi, il suo token CSRF. */
    private MockHttpServletResponse api(Account attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        Accesso accesso = accessi.get(attore.id());
        if (accesso == null) {
            MockHttpSession sessione = http.accedi(attore);
            accesso = new Accesso(sessione, http.csrf(sessione));
            accessi.put(attore.id(), accesso);
        }
        return http.esegui(richiesta.accept(MediaType.APPLICATION_JSON).session(accesso.sessione())
            .header(accesso.csrf().header(), accesso.csrf().token()));
    }
}
