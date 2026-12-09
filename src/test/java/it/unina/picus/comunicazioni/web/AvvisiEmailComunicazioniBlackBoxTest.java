package it.unina.picus.comunicazioni.web;

import static it.unina.picus.shared.ClientHttp.assertDiniegoSenzaCorpo;
import static it.unina.picus.shared.ClientHttp.assertNonAutenticatoSenzaDati;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockPart;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.comunicazioni.interno.applicazione.AvvisiEmailComunicazioni;
import it.unina.picus.comunicazioni.web.PostaDiProvaAvvisi.Email;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.Capacita;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.ClientHttp.Csrf;
import it.unina.picus.shared.ClientHttp.SessioneAnonima;
import it.unina.picus.shared.ScenarioAccessi;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * Suite black box della User Story
 * <a href="https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/261">#261 Ricevere via email le notifiche
 * delle comunicazioni del Banco</a>, sotto-issue di test
 * <a href="https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/321">#321</a>.
 *
 * <h2>Fonti</h2>
 * <p>Gli esiti attesi vengono dai criteri di accettazione della #261: CA-01 notifica in app e avviso email ai soli
 * destinatari selezionati, CA-02 email con solo avviso e link che porta alla comunicazione chi è autorizzato,
 * CA-03 errore di invio email ed esito distinto per il Banco con ripetizione senza duplicati, CA-04 l'avviso email
 * non vale come conferma. Rotte e formati sono quelli letti in {@code src/main}: invio e consultazione
 * ({@code /api/comunicazioni}), riscontri e conferma della #56 ({@code …/riscontri}, {@code …/ricezione}), centro
 * notifiche ({@code /api/notifiche}), avvisi email ({@code …/avvisi-email} e {@code …/avvisi-email/ripetizione}) e
 * pagina della comunicazione ({@code /comunicazioni/{id}}).</p>
 *
 * <h2>Confine esterno</h2>
 * <p>Il server di posta è sostituito da {@link PostaDiProvaAvvisi} attraverso il bean pubblico
 * {@code JavaMailSender}; {@code spring.mail.host} valorizzato e nessun profilo {@code dev}/{@code test} attivo fanno
 * scegliere a PICUS la spedizione SMTP reale, che costruisce le email come in esercizio. Il controllo periodico
 * della coda è ridotto a un secondo con {@code picus.comunicazioni.avvisi-email.intervallo}. Le attese fra i
 * tentativi automatici (1, 2, 4 e 8 minuti) restano quelle del servizio: il test le attraversa facendo avanzare
 * {@link OrologioDiProva}, che sostituisce il bean pubblico {@code Clock} nel solo contesto della suite. L'orologio
 * parte avanti rispetto a quello di sistema, così gli avvisi della suite non sono ancora dovuti per il lavoro
 * periodico degli altri contesti sullo stesso database. Il contesto si chiude a fine classe, così il suo lavoro
 * periodico non tratta gli avvisi delle suite eseguite dopo.</p>
 *
 * <h2>Approccio</h2>
 * <ul>
 *   <li>Account nuovi per ogni test ({@link ScenarioAccessi}); comunicazioni, notifiche, avvisi e conferme nascono
 *       e si leggono solo dalle rotte HTTP, con login reale e token CSRF ({@link ClientHttp}).</li>
 *   <li>Robustezza: ogni lettura è filtrata per identificativo della comunicazione o per indirizzo email del test,
 *       mai su elenchi condivisi; «senza modifiche» confronta i conteggi degli effetti prima e dopo.</li>
 *   <li>L'esito asincrono della spedizione si attende con polling e timeout esplicito ({@link #ENTRO}).</li>
 *   <li>La capacità della #261 si richiede prima di preparare i dati: se manca il test fallisce, perché è
 *       consegnata.</li>
 * </ul>
 *
 * <h2>Tecniche di progettazione</h2>
 * <ul>
 *   <li><b>Classi di equivalenza</b> sul tipo di gruppo (OPT, operatori, misto) e sugli account (selezionati e
 *       no, OPT e operatori, Banco).</li>
 *   <li><b>Matrice ruolo × risorsa</b> per il link dell'email e per le rotte degli avvisi: destinatario OPT,
 *       destinatario operatore, non destinatario, Banco, non autenticato.</li>
 *   <li><b>Transizioni di stato</b> dell'avviso e del riscontro: in coda, inviato o in coda dopo un errore, ogni
 *       tentativo fino a non riuscito, di nuovo in coda con la ripetizione e inviato; riscontro vuoto dopo email e
 *       apertura, valorizzato solo dopo la conferma esplicita.</li>
 *   <li><b>Valori limite</b> sui tentativi: il quarto errore lascia l'avviso in coda, il quinto lo chiude.</li>
 *   <li><b>Idempotenza</b>: la ripetizione chiesta due volte recupera un avviso la prima volta e nessuno la seconda,
 *       con i conteggi degli effetti confrontati prima e dopo.</li>
 *   <li><b>Controlli negativi accanto ai positivi</b>: un sistema che non spedisce a nessuno o che nega tutto non
 *       supera la suite.</li>
 * </ul>
 *
 * <h2>Esecuzione</h2>
 * <p>{@code ./mvnw test -Dgroups=US-261}, con Docker attivo per PostgreSQL 17.</p>
 */
@Tag("US-261")
@DisplayName("#261 · Avvisi email delle comunicazioni del Banco")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = {
        "spring.mail.host=posta.picus.test",
        "picus.comunicazioni.avvisi-email.intervallo=PT1S"})
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class AvvisiEmailComunicazioniBlackBoxTest extends BlackBoxPostgresTest {

    /** Attesa massima dell'esito asincrono di una spedizione: il ciclo parte al commit dell'invio. */
    private static final Duration ENTRO = Duration.ofSeconds(15);
    /** Intervallo fra due letture durante l'attesa. */
    private static final Duration PASSO = Duration.ofMillis(100);
    /** Finestra in cui gli effetti di una ripetizione devono restare invariati: tre cicli del lavoro periodico. */
    private static final Duration FINESTRA_STABILE = Duration.ofSeconds(3);
    /** Tentativi automatici di un giro, dal contratto della #261. */
    private static final int TENTATIVI_MASSIMI = 5;
    /** Avanzamento dell'orologio di prova: supera l'attesa più lunga fra due tentativi (8 minuti). */
    private static final Duration OLTRE_L_ATTESA_PIU_LUNGA = Duration.ofMinutes(8).plusSeconds(5);
    /** Dopo un avanzamento senza progressi l'orologio avanza di nuovo: più di un ciclo del lavoro periodico. */
    private static final Duration RIAVANZA_DOPO = Duration.ofSeconds(3);

    private static final String INVIO = "/api/comunicazioni";
    private static final String CONSULTA = "/api/comunicazioni/{id}";
    private static final String RICEVUTE = "/api/comunicazioni/ricevute";
    private static final String RISCONTRI = "/api/comunicazioni/{id}/riscontri";
    private static final String CONFERMA = "/api/comunicazioni/{id}/ricezione";
    private static final String AVVISI = "/api/comunicazioni/{id}/avvisi-email";
    private static final String RIPETIZIONE = "/api/comunicazioni/{id}/avvisi-email/ripetizione";
    private static final String NOTIFICHE = "/api/notifiche";
    private static final String NON_LETTE = "/api/notifiche/non-lette";
    private static final String LOGIN_FORM = "/login";
    private static final String PAGINA = "/comunicazioni/{id}";
    private static final String MODULO_PAGINA = "/js/pagina-comunicazione.js";

    private static final Set<String> CAMPI_AVVISO =
            Set.of("destinatarioId", "nomeVisualizzato", "stato", "tentativi", "aggiornatoIl");
    private static final Pattern LINK = Pattern.compile("https?://[^\\s\"'<>]+");

    /** Ruoli della matrice ruolo × risorsa. */
    enum Attore {
        DESTINATARIO_OPT, DESTINATARIO_OPERATORE, NON_DESTINATARIO, BANCO, NON_AUTENTICATO
    }

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private PostaDiProvaAvvisi posta;

    @Autowired
    private OrologioDiProva orologio;

    @Value("${picus.app.base-url}")
    private String baseUrl;

    private ClientHttp http;
    private final Map<UUID, MockHttpSession> sessioni = new HashMap<>();
    private final Map<UUID, Csrf> token = new HashMap<>();

    @BeforeEach
    void preparaClient() {
        http = new ClientHttp(web);
        sessioni.clear();
        token.clear();
    }

    /** Gli avvisi rimasti in coda di un test finito vengono consegnati, senza fermare i cicli dei test successivi. */
    @AfterEach
    void ripristinaPosta() {
        posta.ripristinaTutti();
    }

    // ================================================================== CA-01

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"GRUPPO_OPT", "GRUPPO_OPERATORI", "GRUPPO_OPT_E_OPERATORI"})
    @DisplayName("CA-01 · i destinatari selezionati ricevono notifica in app e avviso email al recapito del proprio "
            + "account; gli altri account nessuno dei due")
    void soloISelezionatiRicevonoNotificaEdEmail(String tipo) throws Exception {
        avvisiEmail();
        Account banco = scenario.banco();
        Account opt = scenario.optRichiedente();
        Account altraOpt = scenario.optRichiedente();
        Account operatore = scenario.operatore(TipoErogatore.INTERNO_BANCO);
        Account altroOperatore = scenario.operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        List<Account> selezionati = switch (tipo) {
            case "GRUPPO_OPT" -> List.of(opt);
            case "GRUPPO_OPERATORI" -> List.of(operatore);
            default -> List.of(opt, operatore);
        };
        List<Account> esclusi = List.of(opt, altraOpt, operatore, altroOperatore, banco).stream()
                .filter(account -> !selezionati.contains(account)).toList();
        Map<UUID, Long> nonLettePrima = new HashMap<>();
        for (Account account : List.of(opt, altraOpt, operatore, altroOperatore)) {
            nonLettePrima.put(account.id(), nonLette(account));
        }

        UUID id = invia(banco, tipo, selezionati, marcatore());

        List<Map<String, Object>> avvisi = attendiAvvisi(banco, id, tuttiTrattati());
        assertEquals(ids(selezionati), avvisi.stream().map(avviso -> avviso.get("destinatarioId")).collect(
                Collectors.toSet()), "un avviso email per ogni destinatario selezionato e per nessun altro");
        for (Account destinatario : selezionati) {
            Map<String, Object> avviso = avvisoDi(avvisi, destinatario);
            assertEquals("INVIATO", avviso.get("stato"), "avviso accettato dal server di posta");
            assertEquals(1, ((Number) avviso.get("tentativi")).intValue());
            assertEquals(destinatario.nome(), avviso.get("nomeVisualizzato"));
            List<Email> ricevute = posta.per(destinatario.email());
            assertEquals(1, ricevute.size(), () -> destinatario.ruolo() + ": una sola email al recapito dell'account");
            assertEquals(List.of(destinatario.email()), ricevute.get(0).to(),
                    "il campo To è il recapito del destinatario");
            assertEquals(List.of(destinatario.email()), ricevute.get(0).consegna(),
                    "nessuna copia in Cc o Ccn: l'email raggiunge solo il destinatario");
            assertEquals(1, notificheDi(destinatario, id), () -> destinatario.ruolo() + ": una notifica in app");
            assertEquals(nonLettePrima.get(destinatario.id()) + 1, nonLette(destinatario),
                    "la notifica in app è tra le non lette");
        }
        for (Account escluso : esclusi) {
            assertEquals(List.of(), posta.per(escluso.email()), () -> escluso.ruolo() + " escluso: nessuna email");
            if (!escluso.equals(banco)) {
                assertEquals(0, notificheDi(escluso, id), () -> escluso.ruolo() + " escluso: nessuna notifica");
                assertEquals(nonLettePrima.get(escluso.id()), nonLette(escluso), "non lette invariate");
            }
        }
    }

    // ================================================================== CA-02

    @Test
    @DisplayName("CA-02 · l'email contiene solo l'avviso e il link a PICUS: niente titolo, testo, allegati o token")
    void emailSoloAvvisoELink() throws Exception {
        avvisiEmail();
        Account banco = scenario.banco();
        Account opt = scenario.optRichiedente();
        Account operatore = scenario.operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        String marcatore = marcatore();
        String allegato = "allegato-" + marcatore + ".txt";

        UUID id = inviaConAllegato(banco, List.of(opt, operatore), marcatore, allegato);

        attendiAvvisi(banco, id, tuttiTrattati());
        for (Account destinatario : List.of(opt, operatore)) {
            List<Email> ricevute = posta.per(destinatario.email());
            assertEquals(1, ricevute.size());
            Email email = ricevute.get(0);
            String testo = email.testoCompleto();
            assertFalse(email.testi().isEmpty(), "l'email ha un testo con l'avviso");
            assertFalse(testo.contains(marcatore), "né titolo, né testo, né nome dell'allegato nell'email");
            assertEquals(List.of(), email.allegati(), "nessun allegato nell'email");
            assertTrue(email.file().stream().noneMatch(nome -> nome.contains(marcatore) || nome.endsWith(".txt")),
                    () -> "l'allegato della comunicazione non è tra le parti dell'email: " + email.file());
            Set<String> link = linkDi(email);
            assertEquals(1, link.size(), () -> "un solo link, a PICUS: " + link);
            String indirizzo = link.iterator().next();
            assertTrue(indirizzo.startsWith(senzaBarraFinale(baseUrl) + "/"), () -> "link fuori da PICUS: " + indirizzo);
            URI uri = URI.create(indirizzo);
            assertNull(uri.getRawQuery(), "nessun parametro nel link: niente token");
            assertNull(uri.getRawFragment(), "nessun frammento nel link: niente token");
            assertFalse(indirizzo.toLowerCase(Locale.ROOT).contains("token"), "nessun token nel link");
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Attore.class)
    @DisplayName("CA-02 · chi segue il link dell'email accede a PICUS e consulta la comunicazione solo se autorizzato")
    void linkPortaAllaComunicazioneSoloSeAutorizzato(Attore attore) throws Exception {
        avvisiEmail();
        Account banco = scenario.banco();
        Account opt = scenario.optRichiedente();
        Account operatore = scenario.operatore(TipoErogatore.INTERNO_BANCO);
        Account estraneo = scenario.optRichiedente();
        String marcatore = marcatore();
        UUID id = invia(banco, "GRUPPO_OPT_E_OPERATORI", List.of(opt, operatore), marcatore);
        attendiAvvisi(banco, id, tuttiTrattati());
        Account emailDi = attore == Attore.DESTINATARIO_OPERATORE ? operatore : opt;
        String percorso = URI.create(unicoLink(posta.per(emailDi.email()).get(0))).getRawPath();

        // Il link si apre come nel browser, senza sessione: PICUS chiede l'accesso.
        SessioneAnonima anonima = http.sessioneAnonima();
        MockHttpServletResponse apertura = http.esegui(get(percorso).session(anonima.sessione())
                .accept(MediaType.TEXT_HTML));
        assertEquals(302, apertura.getStatus(), "senza accesso il link porta al login");
        assertTrue(URI.create(apertura.getRedirectedUrl()).getPath().equals(LOGIN_FORM),
                () -> "atteso il login, ricevuto " + apertura.getRedirectedUrl());
        assertFalse(apertura.getContentAsString().contains(marcatore));

        if (attore == Attore.NON_AUTENTICATO) {
            assertNonAutenticatoSenzaDati(http.esegui(get(CONSULTA, id).accept(MediaType.APPLICATION_JSON)));
            return;
        }
        Account chi = switch (attore) {
            case DESTINATARIO_OPT -> opt;
            case DESTINATARIO_OPERATORE -> operatore;
            case NON_DESTINATARIO -> estraneo;
            default -> banco;
        };
        // Accesso dal modulo della pagina di login: PICUS riporta alla pagina del link.
        Csrf csrf = http.csrf(anonima.sessione());
        MockHttpServletResponse accesso = http.esegui(post(LOGIN_FORM).session(anonima.sessione())
                .header(csrf.header(), csrf.token())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("username", chi.email())
                .param("password", ScenarioAccessi.PASSWORD));
        assertEquals(302, accesso.getStatus(), "credenziali di prova accettate");
        URI ritorno = URI.create(accesso.getRedirectedUrl());
        assertEquals(percorso, ritorno.getRawPath(), "dopo l'accesso si torna alla pagina del link");

        MockHttpServletRequestBuilder pagina = get(ritorno.getRawPath()).accept(MediaType.TEXT_HTML);
        if (ritorno.getRawQuery() != null) {
            pagina = get(ritorno.getRawPath() + "?" + ritorno.getRawQuery()).accept(MediaType.TEXT_HTML);
        }
        http.richiediEndpointConsegnato(get(percorso).accept(MediaType.TEXT_HTML));
        MockHttpServletResponse risposta = http.esegui(pagina.session(anonima.sessione()));
        String html = risposta.getContentAsString(StandardCharsets.UTF_8);
        if (attore == Attore.NON_DESTINATARIO) {
            assertEquals(403, risposta.getStatus(), "un account non destinatario non consulta la comunicazione");
            assertFalse(html.contains(marcatore), "nessun dato della comunicazione nel diniego");
            assertDiniegoSenzaCorpo(api(chi, get(CONSULTA, id)));
        } else {
            assertEquals(200, risposta.getStatus(), () -> attore + " consulta la comunicazione dal link");
            assertTrue(html.contains("data-comunicazione-id=\"" + id + "\""), "pagina della comunicazione del link");
            assertTrue(html.contains("Titolo " + marcatore), "titolo consultabile in PICUS");
            assertTrue(html.contains("Testo riservato " + marcatore), "testo consultabile in PICUS");
        }
    }

    // ================================================================== CA-03

    @Test
    @DisplayName("CA-03 · con l'email non partita comunicazione e notifica in app restano disponibili e il Banco vede "
            + "l'esito email distinto dall'invio in app")
    void erroreEmailNonTogliendoComunicazioneENotifica() throws Exception {
        avvisiEmail();
        Account banco = scenario.banco();
        Account guasto = scenario.optRichiedente();
        Account riuscito = scenario.operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        posta.guastoPer(guasto.email());
        String marcatore = marcatore();

        UUID id = invia(banco, "GRUPPO_OPT_E_OPERATORI", List.of(guasto, riuscito), marcatore);

        List<Map<String, Object>> avvisi = attendiAvvisi(banco, id, elenco ->
                elenco.size() == 2 && "INVIATO".equals(statoDi(elenco, riuscito))
                        && tentativiDi(elenco, guasto) >= 1 && "IN_CODA".equals(statoDi(elenco, guasto)));
        assertTrue(posta.rifiutatePer(guasto.email()) >= 1, "il server di posta ha rifiutato l'email");
        assertEquals(List.of(), posta.per(guasto.email()), "nessuna email accettata per il destinatario guasto");
        assertEquals(1, posta.per(riuscito.email()).size());
        assertEquals(1, tentativiDi(avvisi, guasto), "un solo tentativo prima dell'attesa crescente");

        // La comunicazione e la notifica in app non dipendono dall'email.
        Map<String, Object> consultata = json(api(guasto, get(CONSULTA, id)), 200);
        assertEquals("Titolo " + marcatore, consultata.get("titolo"));
        assertEquals("Testo riservato " + marcatore, consultata.get("contenuto"));
        assertEquals(1, notificheDi(guasto, id), "notifica in app presente nonostante l'errore email");
        assertEquals(1, notificheDi(riuscito, id));

        // Il Banco legge l'invio in app (destinatari, riscontri) separato dall'esito email.
        Map<String, Object> inviata = json(api(banco, get(CONSULTA, id)), 200);
        assertEquals(2, ((Number) inviata.get("destinatari")).intValue(), "invio in app a entrambi");
        List<Map<String, Object>> riscontri = riscontri(banco, id);
        assertEquals(ids(List.of(guasto, riuscito)), riscontri.stream().map(r -> r.get("destinatarioId"))
                .collect(Collectors.toSet()), "entrambi tra i riscontri dell'invio in app");
        assertEquals("IN_CODA", statoDi(avvisi, guasto), "esito email del destinatario guasto: non partita");
        assertEquals("INVIATO", statoDi(avvisi, riuscito), "esito email del destinatario raggiunto");
    }

    @Test
    @DisplayName("CA-03 · avviso arrivato a NON_RIUSCITO: la prima ripetizione lo rimette in coda e lo consegna, la "
            + "seconda non recupera nulla; una sola comunicazione, una notifica per destinatario e nessuna email nuova "
            + "a chi l'aveva già ricevuta")
    void reinvioDiUnAvvisoNonRiuscito() throws Exception {
        avvisiEmail();
        Account banco = scenario.banco();
        Account guasto = scenario.optRichiedente();
        Account riuscito = scenario.operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        posta.guastoPer(guasto.email());
        String marcatore = marcatore();
        UUID id = invia(banco, "GRUPPO_OPT_E_OPERATORI", List.of(guasto, riuscito), marcatore);

        List<Map<String, Object>> esauriti = esaurisciTentativi(banco, id, guasto, riuscito);

        // Il Banco vede l'email non partita, distinta dall'invio in app che resta a entrambi.
        assertEquals("NON_RIUSCITO", statoDi(esauriti, guasto));
        assertEquals(TENTATIVI_MASSIMI, tentativiDi(esauriti, guasto));
        assertEquals("INVIATO", statoDi(esauriti, riuscito));
        assertEquals(TENTATIVI_MASSIMI, posta.rifiutatePer(guasto.email()), "un rifiuto del server per tentativo");
        assertEquals(List.of(), posta.per(guasto.email()));
        assertEquals("Titolo " + marcatore, json(api(guasto, get(CONSULTA, id)), 200).get("titolo"),
                "la comunicazione resta consultabile dal destinatario non raggiunto via email");
        assertEquals(2, ((Number) json(api(banco, get(CONSULTA, id)), 200).get("destinatari")).intValue());
        assertEquals(ids(List.of(guasto, riuscito)), riscontri(banco, id).stream()
                .map(riscontro -> riscontro.get("destinatarioId")).collect(Collectors.toSet()));

        posta.ripristinaPer(guasto.email());
        Effetti prima = effetti(guasto, riuscito);
        assertEquals(Map.of(guasto.id(), 1L, riuscito.id(), 1L), prima.ricevute(),
                "una sola comunicazione ricevuta da ciascun destinatario riservato");
        assertEquals(Map.of(guasto.id(), 1L, riuscito.id(), 1L), prima.notifiche(), "una notifica per destinatario");
        assertEquals(Map.of(guasto.id(), 0, riuscito.id(), 1), prima.email());

        Map<String, Object> primaRipetizione = json(api(banco, post(RIPETIZIONE, id)), 200);
        assertEquals(1, ((Number) primaRipetizione.get("rimessiInCoda")).intValue(), "l'avviso non riuscito torna in coda");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rimessi = (List<Map<String, Object>>) primaRipetizione.get("avvisi");
        assertEquals("IN_CODA", statoDi(rimessi, guasto));
        assertEquals(0, tentativiDi(rimessi, guasto), "un nuovo giro di tentativi");
        assertEquals("INVIATO", statoDi(rimessi, riuscito), "l'avviso già riuscito resta com'è");

        List<Map<String, Object>> consegnati = attendiAvvisi(banco, id,
                elenco -> "INVIATO".equals(statoDi(elenco, guasto)));
        assertEquals(1, tentativiDi(consegnati, guasto));
        List<Email> ricevute = posta.per(guasto.email());
        assertEquals(1, ricevute.size(), "una email al destinatario prima non raggiunto");
        assertEquals(List.of(guasto.email()), ricevute.get(0).to());
        assertEquals(List.of(guasto.email()), ricevute.get(0).consegna());

        Map<String, Object> secondaRipetizione = json(api(banco, post(RIPETIZIONE, id)), 200);
        assertEquals(0, ((Number) secondaRipetizione.get("rimessiInCoda")).intValue(), "nulla da recuperare");

        Map<UUID, Integer> emailAttese = new LinkedHashMap<>(prima.email());
        emailAttese.put(guasto.id(), 1);
        restaUguale(() -> effetti(guasto, riuscito),
                new Effetti(prima.ricevute(), prima.notifiche(), emailAttese, prima.rifiutate()),
                "una sola comunicazione, una notifica per destinatario e una sola email per ciascuno");
    }

    @Test
    @DisplayName("CA-03 · senza avvisi falliti la ripetizione, chiesta due volte, non recupera nulla e non crea una "
            + "seconda comunicazione né duplica notifiche in app o email già riuscite")
    void ripetizioneDueVolteSenzaDuplicati() throws Exception {
        avvisiEmail();
        Account banco = scenario.banco();
        Account guasto = scenario.optRichiedente();
        Account riuscito = scenario.operatore(TipoErogatore.INTERNO_BANCO);
        posta.guastoPer(guasto.email());
        UUID id = invia(banco, "GRUPPO_OPT_E_OPERATORI", List.of(guasto, riuscito), marcatore());
        attendiAvvisi(banco, id, elenco -> elenco.size() == 2 && "INVIATO".equals(statoDi(elenco, riuscito))
                && tentativiDi(elenco, guasto) >= 1);
        Effetti prima = effetti(guasto, riuscito);

        for (int volta = 1; volta <= 2; volta++) {
            Map<String, Object> ripetizione = json(api(banco, post(RIPETIZIONE, id)), 200);
            assertEquals(Set.of("rimessiInCoda", "avvisi"), ripetizione.keySet());
            assertEquals(0, ((Number) ripetizione.get("rimessiInCoda")).intValue(),
                    "nessun avviso ha esaurito i tentativi: nulla da rimettere in coda");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> avvisi = (List<Map<String, Object>>) ripetizione.get("avvisi");
            assertEquals("INVIATO", statoDi(avvisi, riuscito), "l'avviso già riuscito resta com'è");
        }

        restaUguale(() -> effetti(guasto, riuscito), prima,
                "comunicazioni, notifiche ed email invariate dopo due ripetizioni");
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Attore.class)
    @DisplayName("CA-03 · esiti email e ripetizione sono del solo Banco: gli altri ricevono il diniego, senza effetti")
    void avvisiEmailSoloAlBanco(Attore attore) throws Exception {
        avvisiEmail();
        Account banco = scenario.banco();
        Account opt = scenario.optRichiedente();
        Account operatore = scenario.operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        Account estraneo = scenario.operatore(TipoErogatore.INTERNO_BANCO);
        posta.guastoPer(opt.email());
        UUID id = invia(banco, "GRUPPO_OPT_E_OPERATORI", List.of(opt, operatore), marcatore());
        attendiAvvisi(banco, id, elenco -> elenco.size() == 2 && "INVIATO".equals(statoDi(elenco, operatore))
                && tentativiDi(elenco, opt) >= 1);
        Effetti prima = effetti(opt, operatore);
        http.richiediEndpointConsegnato(get(AVVISI, id).accept(MediaType.APPLICATION_JSON));
        http.richiediEndpointConsegnato(post(RIPETIZIONE, id).accept(MediaType.APPLICATION_JSON));

        switch (attore) {
            case NON_AUTENTICATO -> {
                assertNonAutenticatoSenzaDati(http.esegui(get(AVVISI, id).accept(MediaType.APPLICATION_JSON)));
                assertNonAutenticatoSenzaDati(http.esegui(post(RIPETIZIONE, id).accept(MediaType.APPLICATION_JSON)));
            }
            case BANCO -> {
                List<Map<String, Object>> avvisi = avvisi(banco, id);
                assertEquals(ids(List.of(opt, operatore)), avvisi.stream().map(a -> a.get("destinatarioId"))
                        .collect(Collectors.toSet()));
                assertEquals(0, ((Number) json(api(banco, post(RIPETIZIONE, id)), 200).get("rimessiInCoda"))
                        .intValue());
            }
            default -> {
                Account chi = switch (attore) {
                    case DESTINATARIO_OPT -> opt;
                    case DESTINATARIO_OPERATORE -> operatore;
                    default -> estraneo;
                };
                assertDiniegoSenzaCorpo(api(chi, get(AVVISI, id)));
                assertDiniegoSenzaCorpo(api(chi, post(RIPETIZIONE, id)));
            }
        }
        assertEquals(prima, effetti(opt, operatore), "nessun effetto su comunicazioni, notifiche ed email");
    }

    @Test
    @DisplayName("CA-03 · il contratto Java degli avvisi email nega a OPT e operatori, destinatari o no")
    void contrattoJavaNegatoAiNonBanco() throws Exception {
        AvvisiEmailComunicazioni avvisi = avvisiEmail();
        Account banco = scenario.banco();
        Account opt = scenario.optRichiedente();
        Account operatore = scenario.operatore(TipoErogatore.INTERNO_BANCO);
        Account estraneo = scenario.optRichiedente();
        UUID id = invia(banco, "GRUPPO_OPT_E_OPERATORI", List.of(opt, operatore), marcatore());
        attendiAvvisi(banco, id, tuttiTrattati());
        Effetti prima = effetti(opt, operatore);

        for (Account chi : List.of(opt, operatore, estraneo)) {
            assertNegato(() -> avvisi.elenco(chi.identita(), id));
            assertNegato(() -> avvisi.ripeti(chi.identita(), id));
        }
        assertEquals(2, avvisi.elenco(banco.identita(), id).size(), "controllo positivo: il Banco legge gli avvisi");
        assertEquals(prima, effetti(opt, operatore), "nessun effetto dai tentativi negati");
    }

    @Test
    @DisplayName("CA-03 · interfaccia: la pagina renderizzata per il Banco carica il modulo che mostra gli esiti email "
            + "accanto alle conferme e chiede la ripetizione")
    void paginaDelBancoCaricaIlModuloDegliAvvisi() throws Exception {
        avvisiEmail();
        Account banco = scenario.banco();
        Account opt = scenario.optRichiedente();
        UUID id = invia(banco, "GRUPPO_OPT", List.of(opt), marcatore());
        http.richiediEndpointConsegnato(get(PAGINA, id).accept(MediaType.TEXT_HTML));

        MockHttpServletResponse paginaBanco = http.esegui(get(PAGINA, id).session(sessione(banco))
                .accept(MediaType.TEXT_HTML));
        assertEquals(200, paginaBanco.getStatus());
        String html = paginaBanco.getContentAsString(StandardCharsets.UTF_8);
        assertTrue(html.contains("data-comunicazione-id=\"" + id + "\""), "pagina della comunicazione inviata");
        assertTrue(Pattern.compile("<script\\b[^>]*src=\"" + Pattern.quote(MODULO_PAGINA) + "\"[^>]*type=\"module\"")
                .matcher(html).find(), "la pagina carica il modulo della comunicazione");
        assertTrue(html.contains("data-conferme"), "sezione delle conferme, dove il modulo aggiunge gli esiti email");
        assertTrue(html.contains("data-avviso-email"), "riga «Avviso anche via email» del Banco");

        MockHttpServletResponse paginaOpt = http.esegui(get(PAGINA, id).session(sessione(opt))
                .accept(MediaType.TEXT_HTML));
        assertEquals(200, paginaOpt.getStatus());
        String htmlOpt = paginaOpt.getContentAsString(StandardCharsets.UTF_8);
        assertFalse(htmlOpt.contains("data-conferme") || htmlOpt.contains("data-avviso-email"),
                "esiti email e conferme sono solo nella pagina del Banco");

        String pagina = statica(banco, MODULO_PAGINA);
        assertTrue(pagina.contains("./dettaglio-comunicazione.js"), "il modulo della pagina avvia il dettaglio");
        String dettaglio = statica(banco, "/js/dettaglio-comunicazione.js");
        assertTrue(dettaglio.contains("./avvisi-email.js"), "il dettaglio usa il modulo degli avvisi email");
        String avvisi = statica(banco, "/js/avvisi-email.js");
        assertTrue(avvisi.contains("/avvisi-email") && avvisi.contains("/ripetizione"),
                "il modulo legge gli esiti e chiede la ripetizione sulle rotte del server");
    }

    private String statica(Account attore, String percorso) throws Exception {
        MockHttpServletResponse risposta = http.esegui(get(percorso).session(sessione(attore)).accept(MediaType.ALL));
        assertEquals(200, risposta.getStatus(), () -> percorso + " non servito");
        return risposta.getContentAsString(StandardCharsets.UTF_8);
    }

    // ================================================================== CA-04

    @Test
    @DisplayName("CA-04 · dopo l'avviso email la conferma non risulta nei riscontri; risulta solo dopo l'azione "
            + "esplicita del destinatario")
    void avvisoEmailNonValeComeConferma() throws Exception {
        avvisiEmail();
        Account banco = scenario.banco();
        Account opt = scenario.optRichiedente();
        Account operatore = scenario.operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        UUID id = invia(banco, "GRUPPO_OPT_E_OPERATORI", List.of(opt, operatore), marcatore());
        List<Map<String, Object>> avvisi = attendiAvvisi(banco, id, tuttiTrattati());
        assertEquals("INVIATO", statoDi(avvisi, opt));
        assertEquals("INVIATO", statoDi(avvisi, operatore));

        assertNull(confermataIl(banco, id, opt), "l'email inviata non è una conferma");
        assertNull(confermataIl(banco, id, operatore), "l'email inviata non è una conferma");

        // Aprire la comunicazione dal link dell'email non è la conferma esplicita della #56.
        String percorso = URI.create(unicoLink(posta.per(opt.email()).get(0))).getRawPath();
        assertEquals(200, http.esegui(get(percorso).session(sessione(opt)).accept(MediaType.TEXT_HTML)).getStatus());
        assertNull(json(api(opt, get(CONSULTA, id)), 200).get("confermataIl"));
        assertNull(confermataIl(banco, id, opt), "aprire il link non conferma la lettura");

        MockHttpServletResponse conferma = api(opt, post(CONFERMA, id));
        String esitoConferma = conferma.getContentAsString(StandardCharsets.UTF_8);
        assertEquals(200, conferma.getStatus(), () -> "conferma esplicita non accettata: " + esitoConferma);

        assertNotNull(confermataIl(banco, id, opt), "la conferma risulta dopo l'azione esplicita");
        assertNull(confermataIl(banco, id, operatore), "chi non ha confermato resta senza conferma");
        assertEquals("INVIATO", statoDi(avvisi(banco, id), opt), "l'avviso email resta un canale distinto");
    }

    // ================================================================== supporto

    /** Capacità della #261, richiesta prima di preparare i dati. */
    private AvvisiEmailComunicazioni avvisiEmail() {
        return scenario.capacita(Capacita.AVVISI_EMAIL_COMUNICAZIONI, AvvisiEmailComunicazioni.class);
    }

    private static String marcatore() {
        return "t261m" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    private static Set<String> ids(List<Account> account) {
        return account.stream().map(a -> a.id().toString()).collect(Collectors.toSet());
    }

    private static String senzaBarraFinale(String indirizzo) {
        return indirizzo.endsWith("/") ? indirizzo.substring(0, indirizzo.length() - 1) : indirizzo;
    }

    /** Invio JSON della comunicazione al gruppo, con titolo e testo marcati. */
    private UUID invia(Account banco, String tipo, List<Account> gruppo, String marcatore) throws Exception {
        MockHttpServletResponse risposta = api(banco, post(INVIO).contentType(MediaType.APPLICATION_JSON)
                .content(corpoInvio(tipo, gruppo, marcatore)));
        return UUID.fromString((String) json(risposta, 201).get("id"));
    }

    /** Invio multipart della comunicazione con un allegato di testo, come il modulo del Banco. */
    private UUID inviaConAllegato(Account banco, List<Account> gruppo, String marcatore, String nomeFile)
            throws Exception {
        MockPart dati = new MockPart("dati", corpoInvio("GRUPPO_OPT_E_OPERATORI", gruppo, marcatore)
                .getBytes(StandardCharsets.UTF_8));
        dati.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        MockPart file = new MockPart("files", nomeFile,
                ("Allegato riservato " + marcatore + "\n").getBytes(StandardCharsets.UTF_8));
        file.getHeaders().setContentType(MediaType.TEXT_PLAIN);
        MockHttpServletRequestBuilder richiesta = post(INVIO).contentType(MediaType.MULTIPART_FORM_DATA)
                .with(request -> {
                    request.addPart(dati);
                    request.addPart(file);
                    return request;
                });
        MockHttpServletResponse risposta = api(banco, richiesta);
        UUID id = UUID.fromString((String) json(risposta, 201).get("id"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> allegati =
                (List<Map<String, Object>>) json(api(banco, get(CONSULTA, id)), 200).get("dettagliAllegati");
        assertEquals(1, allegati.size(), "l'allegato è nella comunicazione in PICUS");
        return id;
    }

    private static String corpoInvio(String tipo, List<Account> gruppo, String marcatore) {
        String ids = gruppo.stream().map(account -> "\"" + account.id() + "\"").collect(Collectors.joining(","));
        return "{\"titolo\":\"Titolo " + marcatore + "\",\"contenuto\":\"Testo riservato " + marcatore
                + "\",\"destinatariTipo\":\"" + tipo + "\",\"gruppo\":[" + ids + "]}";
    }

    private List<Map<String, Object>> avvisi(Account banco, UUID id) throws Exception {
        MockHttpServletResponse risposta = api(banco, get(AVVISI, id));
        String corpo = risposta.getContentAsString(StandardCharsets.UTF_8);
        assertEquals(200, risposta.getStatus(), () -> "avvisi email non leggibili dal Banco: " + corpo);
        List<Map<String, Object>> avvisi = JsonPath.read(corpo, "$");
        avvisi.forEach(avviso -> assertEquals(CAMPI_AVVISO, avviso.keySet()));
        return avvisi;
    }

    private static Predicate<List<Map<String, Object>>> tuttiTrattati() {
        return elenco -> !elenco.isEmpty() && elenco.stream().noneMatch(avviso -> "IN_CODA".equals(avviso.get("stato")));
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
     * Porta l'avviso del destinatario guasto fino a {@code NON_RIUSCITO}: dopo ogni tentativo registrato fa avanzare
     * l'orologio oltre l'attesa e aspetta il tentativo successivo, controllando che ognuno sia registrato. Un solo
     * avanzamento rende dovuto al più un tentativo, perché l'esito registrato fissa il successivo dopo una nuova attesa.
     */
    private List<Map<String, Object>> esaurisciTentativi(Account banco, UUID id, Account guasto, Account riuscito)
            throws Exception {
        List<Map<String, Object>> avvisi = attendiAvvisi(banco, id, elenco -> elenco.size() == 2
                && "INVIATO".equals(statoDi(elenco, riuscito)) && tentativoRegistrato(elenco, guasto, 1));
        for (int tentativo = 2; tentativo <= TENTATIVI_MASSIMI; tentativo++) {
            int atteso = tentativo;
            avvisi = attendiAvanzando(banco, id, elenco -> tentativoRegistrato(elenco, guasto, atteso));
            assertEquals(tentativo, posta.rifiutatePer(guasto.email()), "tentativo " + tentativo + " rifiutato");
        }
        return avvisi;
    }

    /** Il tentativo n-esimo è stato fatto e il suo esito è visibile al Banco: in coda, o non riuscito all'ultimo. */
    private boolean tentativoRegistrato(List<Map<String, Object>> avvisi, Account guasto, int tentativo) {
        String stato = tentativo == TENTATIVI_MASSIMI ? "NON_RIUSCITO" : "IN_CODA";
        return tentativiDi(avvisi, guasto) == tentativo && stato.equals(statoDi(avvisi, guasto))
                && posta.rifiutatePer(guasto.email()) == tentativo;
    }

    /**
     * Fa avanzare l'orologio oltre l'attesa più lunga e aspetta la condizione. Se nel frattempo l'esito del tentativo
     * precedente è stato registrato dopo l'avanzamento, l'avviso non è ancora dovuto: l'orologio avanza di nuovo.
     */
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

    private static Map<String, Object> avvisoDi(List<Map<String, Object>> avvisi, Account account) {
        return avvisi.stream().filter(avviso -> account.id().toString().equals(avviso.get("destinatarioId")))
                .findFirst().orElseThrow(() -> new AssertionError("nessun avviso email per " + account.ruolo()));
    }

    private static String statoDi(List<Map<String, Object>> avvisi, Account account) {
        return avvisi.stream().filter(avviso -> account.id().toString().equals(avviso.get("destinatarioId")))
                .map(avviso -> (String) avviso.get("stato")).findFirst().orElse(null);
    }

    private static int tentativiDi(List<Map<String, Object>> avvisi, Account account) {
        return avvisi.stream().filter(avviso -> account.id().toString().equals(avviso.get("destinatarioId")))
                .map(avviso -> ((Number) avviso.get("tentativi")).intValue()).findFirst().orElse(0);
    }

    private List<Map<String, Object>> riscontri(Account banco, UUID id) throws Exception {
        MockHttpServletResponse risposta = api(banco, get(RISCONTRI, id));
        assertEquals(200, risposta.getStatus());
        return JsonPath.read(risposta.getContentAsString(), "$");
    }

    private Object confermataIl(Account banco, UUID id, Account destinatario) throws Exception {
        return riscontri(banco, id).stream()
                .filter(riscontro -> destinatario.id().toString().equals(riscontro.get("destinatarioId")))
                .findFirst().orElseThrow(() -> new AssertionError("destinatario assente dai riscontri"))
                .get("confermataIl");
    }

    /** Notifiche in app dell'account che riguardano la comunicazione, filtrate per identificativo. */
    private long notificheDi(Account account, UUID id) throws Exception {
        MockHttpServletResponse risposta = api(account, get(NOTIFICHE).param("categoria", "comunicazioni")
                .param("dimensione", "100"));
        Map<String, Object> pagina = json(risposta, 200);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> elementi = (List<Map<String, Object>>) pagina.get("elementi");
        return elementi.stream().filter(notifica -> id.toString().equals(notifica.get("comunicazioneId"))).count();
    }

    private long nonLette(Account account) throws Exception {
        return ((Number) json(api(account, get(NON_LETTE)), 200).get("nonLette")).longValue();
    }

    /**
     * Comunicazioni ricevute dall'account. Gli account della suite sono nuovi e solo suoi: ricevono soltanto le
     * comunicazioni del test, quindi il totale è un dato riservato, e una comunicazione in più (anche con un id nuovo)
     * lo fa crescere.
     */
    private long comunicazioniRicevute(Account destinatario) throws Exception {
        return ((Number) json(api(destinatario, get(RICEVUTE)), 200).get("totale")).longValue();
    }

    /** Notifiche in app delle comunicazioni dell'account riservato al test, qualunque sia la comunicazione. */
    private long notificheComunicazioni(Account destinatario) throws Exception {
        return ((Number) json(api(destinatario, get(NOTIFICHE).param("categoria", "comunicazioni")), 200)
                .get("totale")).longValue();
    }

    /**
     * Conteggi degli effetti osservabili per i destinatari riservati di una comunicazione del test.
     *
     * @param ricevute comunicazioni ricevute, per destinatario
     * @param notifiche notifiche in app delle comunicazioni, per destinatario
     * @param email email accettate dal server di posta, per destinatario
     * @param rifiutate email rifiutate dal server di posta, per destinatario
     */
    private record Effetti(Map<UUID, Long> ricevute, Map<UUID, Long> notifiche, Map<UUID, Integer> email,
            Map<UUID, Integer> rifiutate) {}

    private Effetti effetti(Account... destinatari) throws Exception {
        Map<UUID, Long> ricevute = new LinkedHashMap<>();
        Map<UUID, Long> notifiche = new LinkedHashMap<>();
        Map<UUID, Integer> email = new LinkedHashMap<>();
        Map<UUID, Integer> rifiutate = new LinkedHashMap<>();
        for (Account destinatario : destinatari) {
            ricevute.put(destinatario.id(), comunicazioniRicevute(destinatario));
            notifiche.put(destinatario.id(), notificheComunicazioni(destinatario));
            email.put(destinatario.id(), posta.per(destinatario.email()).size());
            rifiutate.put(destinatario.id(), posta.rifiutatePer(destinatario.email()));
        }
        return new Effetti(ricevute, notifiche, email, rifiutate);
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

    private static Set<String> linkDi(Email email) {
        Set<String> link = new LinkedHashSet<>();
        for (String testo : email.testi()) {
            Matcher trovato = LINK.matcher(testo);
            while (trovato.find()) {
                link.add(trovato.group().replace("&amp;", "&"));
            }
        }
        return link;
    }

    private String unicoLink(Email email) {
        Set<String> link = linkDi(email);
        assertEquals(1, link.size(), () -> "un solo link nell'email: " + link);
        return link.iterator().next();
    }

    private static Map<String, Object> json(MockHttpServletResponse risposta, int stato) throws Exception {
        String corpo = risposta.getContentAsString(StandardCharsets.UTF_8);
        assertEquals(stato, risposta.getStatus(), () -> "stato inatteso, corpo: " + corpo);
        return JsonPath.read(corpo, "$");
    }

    /** Richiesta API con la sessione dell'account e, per i comandi, il suo token CSRF. */
    private MockHttpServletResponse api(Account attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        richiesta.accept(MediaType.APPLICATION_JSON);
        http.richiediEndpointConsegnato(richiesta);
        MockHttpSession sessione = sessione(attore);
        Csrf csrf = token.get(attore.id());
        if (csrf == null) {
            csrf = http.csrf(sessione);
            token.put(attore.id(), csrf);
        }
        return http.esegui(richiesta.session(sessione).header(csrf.header(), csrf.token()));
    }

    private MockHttpSession sessione(Account attore) throws Exception {
        MockHttpSession sessione = sessioni.get(attore.id());
        if (sessione == null) {
            sessione = http.accedi(attore);
            sessioni.put(attore.id(), sessione);
        }
        return sessione;
    }
}
