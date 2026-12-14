package it.unina.picus.comunicazioni.web;

import static it.unina.picus.shared.ClientHttp.assertDiniegoSenzaCorpo;
import static it.unina.picus.shared.ClientHttp.assertNonAutenticatoSenzaDati;
import static org.assertj.core.api.Assertions.assertThat;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.comunicazioni.interno.applicazione.AvvisiEmailComunicazioni;
import it.unina.picus.comunicazioni.interno.applicazione.GiriAvvisiEmail;
import it.unina.picus.comunicazioni.web.PostaDiProvaAvvisi.Email;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.ClientHttp.Csrf;
import it.unina.picus.shared.ClientHttp.SessioneAnonima;
import it.unina.picus.shared.DatiSintetici;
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
 * scegliere a PICUS la spedizione SMTP reale, che costruisce le email come in esercizio. Il primo giro di consegna
 * parte al commit dell'invio; i giri successivi il test li esegue da sé ({@link GiriAvvisiEmail}) invece di aspettare
 * il controllo periodico. Le attese fra i tentativi automatici (1, 2, 4 e 8 minuti) restano quelle del servizio: il
 * test le attraversa facendo avanzare {@link OrologioDiProva}, che sostituisce il bean pubblico {@code Clock} nel solo
 * contesto della suite.</p>
 *
 * <h2>Approccio</h2>
 * <ul>
 *   <li>Account nuovi per ogni test ({@link ScenarioAccessi}); comunicazioni, notifiche, avvisi e conferme nascono
 *       e si leggono solo dalle rotte HTTP, con login reale e token CSRF ({@link ClientHttp}).</li>
 *   <li>Robustezza: ogni lettura è filtrata per identificativo della comunicazione o per indirizzo email del test,
 *       mai su elenchi condivisi; «senza modifiche» confronta i conteggi degli effetti prima e dopo.</li>
 *   <li>L'esito asincrono della spedizione si attende con polling e timeout esplicito (un numero massimo di giri espliciti
 *       ({@link #GIRI_MASSIMI}), dopo che i giri in corso sono finiti: nessuna attesa a tempo.</li>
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
@TestPropertySource(properties = "spring.mail.host=posta.picus.test")
@Execution(ExecutionMode.SAME_THREAD)
class AvvisiEmailComunicazioniBlackBoxTest extends BlackBoxPostgresTest {

    /**
     * Giri espliciti oltre a quello partito al commit prima di dichiarare mancato uno stato atteso: un giro si ferma
     * al primo rifiuto del server di posta, quindi ogni destinatario può chiederne uno.
     */
    private static final int GIRI_MASSIMI = 5;
    /** Giri espliciti dopo i quali gli effetti di una ripetizione devono restare invariati. */
    private static final int GIRI_DI_VERIFICA = 3;
    /** Tentativi automatici di un giro, dal contratto della #261. */
    private static final int TENTATIVI_MASSIMI = 5;
    /** Avanzamento dell'orologio di prova: supera l'attesa più lunga fra due tentativi (8 minuti). */
    private static final Duration OLTRE_L_ATTESA_PIU_LUNGA = Duration.ofMinutes(8).plusSeconds(5);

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
    private static final String LETTURA = "/api/comunicazioni/riepilogo-lettura";
    /** Unico parametro del link dell'avviso (#262): il codice casuale che conta l'apertura dal pulsante. */
    private static final Pattern CODICE_LINK = Pattern.compile("da-email=[0-9a-f]{64}");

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
        assertThat(avvisi.stream().map(avviso -> avviso.get("destinatarioId")).collect(Collectors.toSet()))
                .as("un avviso email per ogni destinatario selezionato e per nessun altro").isEqualTo(ids(selezionati));
        for (Account destinatario : selezionati) {
            Map<String, Object> avviso = avvisoDi(avvisi, destinatario);
            assertThat(avviso.get("stato")).as("avviso accettato dal server di posta").isEqualTo("INVIATO");
            assertThat(((Number) avviso.get("tentativi")).intValue()).isEqualTo(1);
            assertThat(avviso.get("nomeVisualizzato")).isEqualTo(destinatario.nome());
            List<Email> ricevute = posta.per(destinatario.email());
            assertThat(ricevute)
                    .as(() -> destinatario.ruolo() + ": una sola email al recapito dell'account").hasSize(1);
            assertThat(ricevute.get(0).to())
                    .as("il campo To è il recapito del destinatario").isEqualTo(List.of(destinatario.email()));
            assertThat(ricevute.get(0).consegna())
                    .as("nessuna copia in Cc o Ccn: l'email raggiunge solo il destinatario")
                    .isEqualTo(List.of(destinatario.email()));
            assertThat(notificheDi(destinatario, id))
                    .as(() -> destinatario.ruolo() + ": una notifica in app").isEqualTo(1);
            assertThat(nonLette(destinatario))
                    .as("la notifica in app è tra le non lette").isEqualTo(nonLettePrima.get(destinatario.id()) + 1);
        }
        for (Account escluso : esclusi) {
            assertThat(posta.per(escluso.email()))
                    .as(() -> escluso.ruolo() + " escluso: nessuna email").isEqualTo(List.of());
            if (!escluso.equals(banco)) {
                assertThat(notificheDi(escluso, id))
                        .as(() -> escluso.ruolo() + " escluso: nessuna notifica").isEqualTo(0);
                assertThat(nonLette(escluso)).as("non lette invariate").isEqualTo(nonLettePrima.get(escluso.id()));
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
            assertThat(ricevute).hasSize(1);
            Email email = ricevute.get(0);
            String testo = email.testoCompleto();
            assertThat(email.testi()).as("l'email ha un testo con l'avviso").isNotEmpty();
            assertThat(testo).as("né titolo, né testo, né nome dell'allegato nell'email").doesNotContain(marcatore);
            assertThat(email.allegati()).as("nessun allegato nell'email").isEqualTo(List.of());
            assertThat(email.file()).as("l'allegato della comunicazione non è tra le parti dell'email")
                    .noneMatch(nome -> nome.contains(marcatore) || nome.endsWith(".txt"));
            Set<String> link = linkDi(email);
            assertThat(link).as(() -> "un solo link, a PICUS, senza immagini di misurazione: " + link).hasSize(1);
            String indirizzo = link.iterator().next();
            assertThat(indirizzo)
                    .as(() -> "link fuori da PICUS: " + indirizzo).startsWith(senzaBarraFinale(baseUrl) + "/");
            URI uri = URI.create(indirizzo);
            assertThat(uri.getRawQuery()).as("solo il codice che conta l'apertura dal pulsante: niente token")
                    .matches(CODICE_LINK);
            assertThat(uri.getRawFragment()).as("nessun frammento nel link: niente token").isNull();
            assertThat(indirizzo.toLowerCase(Locale.ROOT)).as("nessun token nel link").doesNotContain("token");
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
        URI link = URI.create(unicoLink(posta.per(emailDi.email()).get(0)));
        String percorso = link.getRawPath();
        String conCodice = percorso + "?" + link.getRawQuery();

        // Il link si apre come nel browser, senza sessione: PICUS chiede l'accesso.
        SessioneAnonima anonima = http.sessioneAnonima();
        MockHttpServletResponse apertura = http.esegui(get(conCodice).session(anonima.sessione())
                .accept(MediaType.TEXT_HTML));
        assertThat(apertura.getStatus()).as("senza accesso il link porta al login").isEqualTo(302);
        assertThat(URI.create(apertura.getRedirectedUrl()).getPath()).as("atteso il login").isEqualTo(LOGIN_FORM);
        assertThat(apertura.getContentAsString()).doesNotContain(marcatore);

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
        assertThat(accesso.getStatus()).as("credenziali di prova accettate").isEqualTo(302);
        URI ritorno = URI.create(accesso.getRedirectedUrl());
        assertThat(ritorno.getRawPath()).as("dopo l'accesso si torna alla pagina del link").isEqualTo(percorso);
        assertThat(ritorno.getRawQuery()).as("con il codice del pulsante").startsWith(link.getRawQuery());

        // Il codice conta l'apertura e sparisce dall'indirizzo: la pagina si apre all'indirizzo pulito.
        MockHttpServletResponse dalCodice = http.esegui(get(percorso + "?" + ritorno.getRawQuery())
                .session(anonima.sessione())
                .accept(MediaType.TEXT_HTML));
        assertThat(dalCodice.getStatus()).as("il link con il codice torna all'indirizzo pulito").isEqualTo(302);
        assertThat(dalCodice.getRedirectedUrl()).isEqualTo(percorso);
        int aperteDallEmail = attore == Attore.DESTINATARIO_OPT || attore == Attore.DESTINATARIO_OPERATORE ? 1 : 0;
        assertThat(aperteDallEmail(banco, id)).as(() -> "aperture dall'email contate per " + attore)
                .isEqualTo(aperteDallEmail);
        http.esegui(get(conCodice).session(anonima.sessione()).accept(MediaType.TEXT_HTML));
        assertThat(aperteDallEmail(banco, id)).as("il secondo clic non conta di nuovo").isEqualTo(aperteDallEmail);

        MockHttpServletRequestBuilder pagina = get(percorso).accept(MediaType.TEXT_HTML);
        http.richiediEndpointConsegnato(get(percorso).accept(MediaType.TEXT_HTML));
        MockHttpServletResponse risposta = http.esegui(pagina.session(anonima.sessione()));
        String html = risposta.getContentAsString(StandardCharsets.UTF_8);
        if (attore == Attore.NON_DESTINATARIO) {
            assertThat(risposta.getStatus())
                    .as("un account non destinatario non consulta la comunicazione").isEqualTo(403);
            assertThat(html).as("nessun dato della comunicazione nel diniego").doesNotContain(marcatore);
            assertDiniegoSenzaCorpo(api(chi, get(CONSULTA, id)));
        } else {
            assertThat(risposta.getStatus()).as(() -> attore + " consulta la comunicazione dal link").isEqualTo(200);
            assertThat(html).as("pagina della comunicazione del link").contains("data-comunicazione-id=\"" + id + "\"");
            assertThat(html).as("titolo consultabile in PICUS").contains("Titolo " + marcatore);
            assertThat(html).as("testo consultabile in PICUS").contains("Testo riservato " + marcatore);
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
        assertThat(posta.rifiutatePer(guasto.email())).as("il server di posta ha rifiutato l'email").isPositive();
        assertThat(posta.per(guasto.email()))
                .as("nessuna email accettata per il destinatario guasto").isEqualTo(List.of());
        assertThat(posta.per(riuscito.email())).hasSize(1);
        assertThat(tentativiDi(avvisi, guasto)).as("un solo tentativo prima dell'attesa crescente").isEqualTo(1);

        // La comunicazione e la notifica in app non dipendono dall'email.
        Map<String, Object> consultata = json(api(guasto, get(CONSULTA, id)), 200);
        assertThat(consultata.get("titolo")).isEqualTo("Titolo " + marcatore);
        assertThat(consultata.get("contenuto")).isEqualTo("Testo riservato " + marcatore);
        assertThat(notificheDi(guasto, id)).as("notifica in app presente nonostante l'errore email").isEqualTo(1);
        assertThat(notificheDi(riuscito, id)).isEqualTo(1);

        // Il Banco legge l'invio in app (destinatari, riscontri) separato dall'esito email.
        Map<String, Object> inviata = json(api(banco, get(CONSULTA, id)), 200);
        assertThat(((Number) inviata.get("destinatari")).intValue()).as("invio in app a entrambi").isEqualTo(2);
        List<Map<String, Object>> riscontri = riscontri(banco, id);
        assertThat(riscontri.stream().map(r -> r.get("destinatarioId")).collect(Collectors.toSet()))
                .as("entrambi tra i riscontri dell'invio in app").isEqualTo(ids(List.of(guasto, riuscito)));
        assertThat(statoDi(avvisi, guasto)).as("esito email del destinatario guasto: non partita").isEqualTo("IN_CODA");
        assertThat(statoDi(avvisi, riuscito)).as("esito email del destinatario raggiunto").isEqualTo("INVIATO");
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
        assertThat(statoDi(esauriti, guasto)).isEqualTo("NON_RIUSCITO");
        assertThat(tentativiDi(esauriti, guasto)).isEqualTo(TENTATIVI_MASSIMI);
        assertThat(statoDi(esauriti, riuscito)).isEqualTo("INVIATO");
        assertThat(posta.rifiutatePer(guasto.email()))
                .as("un rifiuto del server per tentativo").isEqualTo(TENTATIVI_MASSIMI);
        assertThat(posta.per(guasto.email())).isEqualTo(List.of());
        assertThat(json(api(guasto, get(CONSULTA, id)), 200).get("titolo"))
                .as("la comunicazione resta consultabile dal destinatario non raggiunto via email")
                .isEqualTo("Titolo " + marcatore);
        assertThat(((Number) json(api(banco, get(CONSULTA, id)), 200).get("destinatari")).intValue()).isEqualTo(2);
        assertThat(riscontri(banco, id).stream().map(riscontro -> riscontro.get("destinatarioId")).collect(Collectors.toSet()))
                .as("riscontri dell'invio dopo la ripetizione").isEqualTo(ids(List.of(guasto, riuscito)));

        posta.ripristinaPer(guasto.email());
        Effetti prima = effetti(guasto, riuscito);
        assertThat(prima.ricevute())
                .as("una sola comunicazione ricevuta da ciascun destinatario riservato")
                .isEqualTo(Map.of(guasto.id(), 1L, riuscito.id(), 1L));
        assertThat(prima.notifiche())
                .as("una notifica per destinatario").isEqualTo(Map.of(guasto.id(), 1L, riuscito.id(), 1L));
        assertThat(prima.email()).isEqualTo(Map.of(guasto.id(), 0, riuscito.id(), 1));

        Map<String, Object> primaRipetizione = json(api(banco, post(RIPETIZIONE, id)), 200);
        assertThat(((Number) primaRipetizione.get("rimessiInCoda")).intValue())
                .as("l'avviso non riuscito torna in coda").isEqualTo(1);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rimessi = (List<Map<String, Object>>) primaRipetizione.get("avvisi");
        assertThat(statoDi(rimessi, guasto)).isEqualTo("IN_CODA");
        assertThat(tentativiDi(rimessi, guasto)).as("un nuovo giro di tentativi").isEqualTo(0);
        assertThat(statoDi(rimessi, riuscito)).as("l'avviso già riuscito resta com'è").isEqualTo("INVIATO");

        List<Map<String, Object>> consegnati = attendiAvvisi(banco, id,
                elenco -> "INVIATO".equals(statoDi(elenco, guasto)));
        assertThat(tentativiDi(consegnati, guasto)).isEqualTo(1);
        List<Email> ricevute = posta.per(guasto.email());
        assertThat(ricevute).as("una email al destinatario prima non raggiunto").hasSize(1);
        assertThat(ricevute.get(0).to()).isEqualTo(List.of(guasto.email()));
        assertThat(ricevute.get(0).consegna()).isEqualTo(List.of(guasto.email()));

        Map<String, Object> secondaRipetizione = json(api(banco, post(RIPETIZIONE, id)), 200);
        assertThat(((Number) secondaRipetizione.get("rimessiInCoda")).intValue())
                .as("nulla da recuperare").isEqualTo(0);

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
            assertThat(ripetizione).containsOnlyKeys("rimessiInCoda", "avvisi");
            assertThat(((Number) ripetizione.get("rimessiInCoda")).intValue())
                    .as("nessun avviso ha esaurito i tentativi: nulla da rimettere in coda").isEqualTo(0);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> avvisi = (List<Map<String, Object>>) ripetizione.get("avvisi");
            assertThat(statoDi(avvisi, riuscito)).as("l'avviso già riuscito resta com'è").isEqualTo("INVIATO");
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
                assertThat(avvisi.stream().map(a -> a.get("destinatarioId"))
                        .collect(Collectors.toSet())).isEqualTo(ids(List.of(opt, operatore)));
                assertThat(((Number) json(api(banco, post(RIPETIZIONE, id)), 200).get("rimessiInCoda"))
                        .intValue()).isEqualTo(0);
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
        assertThat(effetti(opt, operatore)).as("nessun effetto su comunicazioni, notifiche ed email").isEqualTo(prima);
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
        assertThat(avvisi.elenco(banco.identita(), id)).as("controllo positivo: il Banco legge gli avvisi").hasSize(2);
        assertThat(effetti(opt, operatore)).as("nessun effetto dai tentativi negati").isEqualTo(prima);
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
        assertThat(paginaBanco.getStatus()).isEqualTo(200);
        String html = paginaBanco.getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).as("pagina della comunicazione inviata").contains("data-comunicazione-id=\"" + id + "\"");
        assertThat(Pattern.compile("<script\\b[^>]*src=\"" + Pattern.quote(MODULO_PAGINA) + "\"[^>]*type=\"module\"")
                .matcher(html).find()).as("la pagina carica il modulo della comunicazione").isTrue();
        assertThat(html)
                .as("sezione delle conferme, dove il modulo aggiunge gli esiti email").contains("data-conferme");
        assertThat(html).as("riga «Avviso anche via email» del Banco").contains("data-avviso-email");

        MockHttpServletResponse paginaOpt = http.esegui(get(PAGINA, id).session(sessione(opt))
                .accept(MediaType.TEXT_HTML));
        assertThat(paginaOpt.getStatus()).isEqualTo(200);
        String htmlOpt = paginaOpt.getContentAsString(StandardCharsets.UTF_8);
        assertThat(htmlOpt).as("esiti email e conferme sono solo nella pagina del Banco")
                .doesNotContain("data-conferme", "data-avviso-email");

        String pagina = statica(banco, MODULO_PAGINA);
        assertThat(pagina).as("il modulo della pagina avvia il dettaglio").contains("./dettaglio-comunicazione.js");
        String dettaglio = statica(banco, "/js/dettaglio-comunicazione.js");
        assertThat(dettaglio).as("il dettaglio usa il modulo degli avvisi email").contains("./avvisi-email.js");
        String avvisi = statica(banco, "/js/avvisi-email.js");
        assertThat(avvisi).as("il modulo legge gli esiti e chiede la ripetizione sulle rotte del server")
                .contains("/avvisi-email", "/ripetizione");
    }

    private String statica(Account attore, String percorso) throws Exception {
        MockHttpServletResponse risposta = http.esegui(get(percorso).session(sessione(attore)).accept(MediaType.ALL));
        assertThat(risposta.getStatus()).as(() -> percorso + " non servito").isEqualTo(200);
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
        assertThat(statoDi(avvisi, opt)).isEqualTo("INVIATO");
        assertThat(statoDi(avvisi, operatore)).isEqualTo("INVIATO");

        assertThat(confermataIl(banco, id, opt)).as("l'email inviata non è una conferma").isNull();
        assertThat(confermataIl(banco, id, operatore)).as("l'email inviata non è una conferma").isNull();

        // Aprire la comunicazione dal link dell'email non è la conferma esplicita della #56.
        String percorso = URI.create(unicoLink(posta.per(opt.email()).get(0))).getRawPath();
        assertThat(http.esegui(get(percorso).session(sessione(opt)).accept(MediaType.TEXT_HTML)).getStatus())
                .isEqualTo(200);
        assertThat(json(api(opt, get(CONSULTA, id)), 200).get("confermataIl")).isNull();
        assertThat(confermataIl(banco, id, opt)).as("aprire il link non conferma la lettura").isNull();

        MockHttpServletResponse conferma = api(opt, post(CONFERMA, id));
        String esitoConferma = conferma.getContentAsString(StandardCharsets.UTF_8);
        assertThat(conferma.getStatus()).as(() -> "conferma esplicita non accettata: " + esitoConferma).isEqualTo(200);

        assertThat(confermataIl(banco, id, opt)).as("la conferma risulta dopo l'azione esplicita").isNotNull();
        assertThat(confermataIl(banco, id, operatore)).as("chi non ha confermato resta senza conferma").isNull();
        assertThat(statoDi(avvisi(banco, id), opt)).as("l'avviso email resta un canale distinto").isEqualTo("INVIATO");
    }

    // ================================================================== supporto

    /** Capacità della #261, richiesta prima di preparare i dati. */
    private AvvisiEmailComunicazioni avvisiEmail() {
        return scenario.contratto(AvvisiEmailComunicazioni.class);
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
        assertThat(allegati).as("l'allegato è nella comunicazione in PICUS").hasSize(1);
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
        assertThat(risposta.getStatus()).as(() -> "avvisi email non leggibili dal Banco: " + corpo).isEqualTo(200);
        List<Map<String, Object>> avvisi = JsonPath.read(corpo, "$");
        avvisi.forEach(avviso -> assertThat(avviso.keySet()).isEqualTo(CAMPI_AVVISO));
        return avvisi;
    }

    private static Predicate<List<Map<String, Object>>> tuttiTrattati() {
        return elenco -> !elenco.isEmpty() && elenco.stream().noneMatch(avviso -> "IN_CODA".equals(avviso.get("stato")));
    }

    /**
     * Aspetta la fine dei giri in corso, poi esegue giri espliciti finché gli avvisi non arrivano allo stato atteso,
     * al più {@link #GIRI_MASSIMI}. Senza avanzare l'orologio un giro tratta solo gli avvisi già dovuti.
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
            assertThat(posta.rifiutatePer(guasto.email()))
                    .as("tentativo " + tentativo + " rifiutato").isEqualTo(tentativo);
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
     * Fa avanzare l'orologio oltre l'attesa più lunga, a giri fermi, ed esegue i giri fino alla condizione. Con i giri
     * fermi l'esito del tentativo precedente è già registrato, quindi l'avanzamento rende dovuto un solo tentativo.
     */
    private List<Map<String, Object>> attendiAvanzando(Account banco, UUID id,
            Predicate<List<Map<String, Object>>> condizione) throws Exception {
        DatiSintetici.attendiQuiete();
        orologio.avanza(OLTRE_L_ATTESA_PIU_LUNGA);
        GiriAvvisiEmail.esegui(web);
        return attendiAvvisi(banco, id, condizione);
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
        assertThat(risposta.getStatus()).isEqualTo(200);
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

    /**
     * Verifica che il valore resti uguale dopo {@link #GIRI_DI_VERIFICA} giri espliciti del lavoro di consegna, a giri
     * in corso finiti: fallisce appena cambia.
     */
    private <T> void restaUguale(Lettura<T> lettura, T atteso, String messaggio) throws Exception {
        assertThat(lettura.leggi()).as(messaggio).isEqualTo(atteso);
        DatiSintetici.attendiQuiete();
        for (int giro = 0; giro < GIRI_DI_VERIFICA; giro++) {
            GiriAvvisiEmail.esegui(web);
            assertThat(lettura.leggi()).as(messaggio).isEqualTo(atteso);
        }
    }

    /** Persone che hanno aperto la comunicazione dal pulsante dell'email, come le vede il Banco nella Panoramica. */
    private int aperteDallEmail(Account banco, UUID id) throws Exception {
        List<Map<String, Object>> righe = JsonPath.read(
                api(banco, get(LETTURA).param("dimensione", "100")).getContentAsString(StandardCharsets.UTF_8),
                "$.elementi[?(@.id == '" + id + "')]");
        assertThat(righe).as("la comunicazione è nel riquadro della lettura").hasSize(1);
        int aperte = ((Number) righe.getFirst().get("emailAperte")).intValue();
        assertThat(((Number) righe.getFirst().get("emailConsegnate")).intValue())
                .as("le email consegnate dopo il conteggio dei clic hanno il pulsante misurabile")
                .isPositive().isGreaterThanOrEqualTo(aperte);
        return aperte;
    }

    /** Link dell'avviso: tutti gli indirizzi dell'email, testo e HTML. */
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
        assertThat(link).as(() -> "un solo link nell'email: " + link).hasSize(1);
        return link.iterator().next();
    }

    private static Map<String, Object> json(MockHttpServletResponse risposta, int stato) throws Exception {
        String corpo = risposta.getContentAsString(StandardCharsets.UTF_8);
        assertThat(risposta.getStatus()).as(() -> "stato inatteso, corpo: " + corpo).isEqualTo(stato);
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
