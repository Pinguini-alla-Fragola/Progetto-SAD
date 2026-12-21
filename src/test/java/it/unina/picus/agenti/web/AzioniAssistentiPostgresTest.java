package it.unina.picus.agenti.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.agenti.interno.applicazione.ArchivioAzioni;
import it.unina.picus.agenti.interno.applicazione.PreparazioneAzioni;
import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.ComandiSimultanei;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.DocumentiClientDiProva;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import it.unina.picus.utenze.api.RuoloUtente;
import tools.jackson.databind.json.JsonMapper;

/**
 * Le azioni preparate dagli assistenti, dalla chiamata dello strumento alla conferma nella pagina di PICUS: l'azione
 * non parte senza la conferma dell'account che l'ha chiesta, parte una volta sola, entro dieci minuti, con l'assistente
 * ancora collegato e il ruolo acceso, e lascia la riga nel registro. Luoghi e preferenze li scrive l'utente in PICUS e
 * non tornano mai all'assistente (QS-8B).
 *
 * I test di collaudo della #611 aggiungono il percorso completo della OPT, le conferme simultanee della stessa azione
 * da due sessioni dello stesso account e il caso in cui la richiesta cambia in PICUS tra la preparazione e la
 * conferma: in tutti l'effetto sul dominio avviene al massimo una volta e l'esito coincide con il registro.
 */
@IntegrazionePostgresql
@Tag("task-611")
@DisplayName("Assistenti AI: azioni preparate dall'assistente e confermate in PICUS (QS-8B)")
class AzioniAssistentiPostgresTest {

    private static final String DOMINIO = "assistente.example";
    private static final String CLIENT_ID = "https://" + DOMINIO + "/picus/client.json";
    private static final String RITORNO = "https://" + DOMINIO + "/callback";
    private static final String LETTURA = "picus.lettura";
    private static final String AZIONI = "picus.azioni";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\"\\s+value=\"([^\"]+)\"");
    private static final String LUOGO = "Sala Canarino, piazza Riservata 5";
    private static final String PREFERENZE = "Chiedere del signor Canarone";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private DocumentiClientDiProva documenti;
    @Autowired
    private PlatformTransactionManager transazioni;
    @MockitoSpyBean
    private ArchivioAzioni archivio;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();
    private AssistenteDiProva assistente;
    private final List<String> risposte = new ArrayList<>();

    private long misura;
    private UUID banco;
    private UUID opt;
    private UUID operatore;

    @BeforeEach
    void prepara() throws Exception {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();
        risposte.clear();

        misura = dati.misura("M01");
        banco = dati.banco("Banco di prova");
        opt = dati.opt("OPT Aurora", "napoli");
        operatore = dati.operatore("Canarino Riservatissimo", "INTERNO_BANCO", "napoli", false, misura);

        documenti.pubblica(new DocumentoClient(URI.create(CLIENT_ID), "Assistente di prova", List.of(RITORNO)));
        assistente = new AssistenteDiProva(mvc, CLIENT_ID, RITORNO);
        come(banco).post("/api/assistenti/impostazioni/domini", "{\"dominio\": \"" + DOMINIO + "\"}")
                .andExpect(status().isOk());
        for (String ruolo : List.of("BANCO", "OPT", "OPERATORE")) {
            imposta(ruolo, true);
        }
    }

    @Test
    @DisplayName("La presa in carico parte solo dopo la conferma del Banco, una volta sola, e resta nel registro")
    void presaInCaricoConfermata() throws Exception {
        UUID richiesta = invia();
        String token = collega(banco);

        assertThat(nomiStrumenti(token)).contains("prendi_in_carico", "promemoria_lettura", "dai_assenso",
                "proponi_appuntamento", "segna_notifiche_lette", "esito_azione")
                .doesNotContain("rispondi_disponibilita", "conferma_lettura");

        UUID azione = prepara(token, "prendi_in_carico", Map.of("richiesta", richiesta.toString()));
        assertThat(stato(richiesta)).as("preparare non cambia la richiesta").isEqualTo("CREATA");
        assertThat(JsonPath.<String>read(esito(token, azione), "$.result.structuredContent.stato"))
                .isEqualTo("DA_CONFERMARE");

        come(banco).get("/api/assistenti/account").andExpect(status().isOk())
                .andExpect(jsonPath("$.daConfermare[0].id").value(azione.toString()))
                .andExpect(jsonPath("$.daConfermare[0].etichetta").value("Presa in carico di una richiesta"))
                .andExpect(jsonPath("$.daConfermare[0].completa").value(false))
                .andExpect(jsonPath("$.daConfermare[0].pagina").value("/assistenti/azioni/" + azione));
        assertThat(avvisoAzione(azione)).as("l'azione arriva anche nelle notifiche").isNull();
        pagina(banco, azione).andExpect(status().isOk())
                .andExpect(content().string(containsString("Prendere in carico la richiesta?")))
                .andExpect(content().string(containsString("Assistente di prova")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));

        conferma(banco, azione, Map.of())
                .andExpect(status().isSeeOther())
                .andExpect(header().string("Location", "/assistenti/azioni/" + azione));
        assertThat(stato(richiesta)).isEqualTo("PRESA_IN_CARICO");
        pagina(banco, azione).andExpect(status().isOk())
                .andExpect(content().string(containsString("Richiesta presa in carico.")));
        String esito = esito(token, azione);
        assertThat(JsonPath.<String>read(esito, "$.result.structuredContent.stato")).isEqualTo("ESEGUITA");
        assertThat(JsonPath.<Object>read(esito, "$.result.structuredContent.conferma")).isNull();

        conferma(banco, azione, Map.of()).andExpect(status().isConflict());
        come(banco).get("/api/assistenti/account").andExpect(status().isOk())
                .andExpect(jsonPath("$.daConfermare.length()").value(0));
        assertThat(avvisoAzione(azione)).as("la notifica si chiude con l'esito").isEqualTo("ESEGUITA");

        assertThat(jdbc.queryForList("""
                select esito from registro_operazioni
                where account_id = ? and operazione = 'ASSISTENTE_AZIONE_CONFERMATA' and risorsa = ? order by id
                """, String.class, banco, azione.toString())).containsExactly("RIUSCITA", "CONFLITTO");
    }

    @Test
    @DisplayName("Con un client che sa chiedere, la conferma arriva nella chat: sì esegue una volta, nessuna notifica")
    void confermaNellaChat() throws Exception {
        UUID richiesta = invia();
        String token = collega(banco);
        String argomenti = json(Map.of("richiesta", richiesta.toString()));

        String domanda = domanda(token, "prendi_in_carico", argomenti, "");
        assertThat(JsonPath.<String>read(domanda, "$.result.inputRequests.conferma.params.message"))
                .startsWith("PICUS chiede conferma: Presa in carico di una richiesta.");
        assertThat(stato(richiesta)).as("la domanda non cambia la richiesta").isEqualTo("CREATA");
        assertThat(jdbc.queryForObject("select count(*) from comunicazioni_avvisi_operativi where azione_id is not null",
                Integer.class)).as("nella chat non serve la notifica").isZero();

        String stato = JsonPath.read(domanda, "$.result.requestState");
        String risposta = risposta(token, "prendi_in_carico", argomenti, stato, true);
        assertThat(JsonPath.<String>read(risposta, "$.result.structuredContent.stato")).isEqualTo("ESEGUITA");
        assertThat(stato(richiesta)).isEqualTo("PRESA_IN_CARICO");

        String ripetuta = risposta(token, "prendi_in_carico", argomenti, stato, true);
        assertThat(JsonPath.<String>read(ripetuta, "$.result.structuredContent.stato")).isNotEqualTo("ESEGUITA");
        assertThat(jdbc.queryForList("""
                select esito from registro_operazioni
                where account_id = ? and operazione = 'ASSISTENTE_AZIONE_CONFERMATA' order by id
                """, String.class, banco)).first().isEqualTo("RIUSCITA");
        assertNessunCanarino();
    }

    @Test
    @DisplayName("Nella chat un no annulla; uno stato riusato con altri argomenti o da un altro collegamento è respinto")
    void confermaNellaChatRespinta() throws Exception {
        UUID richiesta = invia();
        UUID altra = invia();
        String token = collega(banco);
        String argomenti = json(Map.of("richiesta", richiesta.toString()));
        String stato = JsonPath.read(domanda(token, "prendi_in_carico", argomenti, ""), "$.result.requestState");

        assistente.strumentoConDomande(token, "prendi_in_carico", json(Map.of("richiesta", altra.toString())),
                        altri(stato, true))
                .andExpect(jsonPath("$..isError", hasItem(true)));
        // Un altro collegamento è un altro assistente: un nuovo consenso dello stesso prenderebbe il posto del primo.
        String altroClient = "https://" + DOMINIO + "/picus/altro.json";
        documenti.pubblica(new DocumentoClient(URI.create(altroClient), "Altro assistente", List.of(RITORNO)));
        String altroToken = new AssistenteDiProva(mvc, altroClient, RITORNO).collega(come(banco), LETTURA, AZIONI)
                .accesso();
        assistente.strumentoConDomande(altroToken, "prendi_in_carico", argomenti, altri(stato, true))
                .andExpect(jsonPath("$..isError", hasItem(true)));
        assistente.strumentoConDomande(token, "prendi_in_carico", argomenti,
                        altri(stato.substring(0, stato.length() - 2) + "xx", true))
                .andExpect(jsonPath("$.result.structuredContent.stato").doesNotExist());
        assertThat(stato(richiesta)).isEqualTo("CREATA");
        assertThat(stato(altra)).isEqualTo("CREATA");

        String no = risposta(token, "prendi_in_carico", argomenti, stato, false);
        assertThat(JsonPath.<String>read(no, "$.result.structuredContent.stato")).isEqualTo("ANNULLATA");
        assertThat(stato(richiesta)).isEqualTo("CREATA");
        assertThat(jdbc.queryForList("""
                select operazione from registro_operazioni
                where account_id = ? and operazione like 'ASSISTENTE_AZIONE_%' order by id
                """, String.class, banco)).containsExactly("ASSISTENTE_AZIONE_ANNULLATA");
    }

    @Test
    @DisplayName("Se il Banco sceglie PICUS anche un client che sa chiedere riceve il link; si conferma dalla notifica")
    void confermaInPicusScelta() throws Exception {
        come(banco).put("/api/assistenti/impostazioni/conferma", "{\"modalita\": \"PICUS\", \"versioneRecord\": 0}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modalita").value("PICUS"));
        UUID richiesta = invia();
        String token = collega(banco);

        String corpo = assistente.strumentoConDomande(token, "prendi_in_carico",
                        json(Map.of("richiesta", richiesta.toString())), "")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<String>read(corpo, "$.result.structuredContent.stato")).isEqualTo("IN_ATTESA");
        UUID azione = UUID.fromString(JsonPath.read(corpo, "$.result.structuredContent.azione"));
        come(banco).get("/api/notifiche").andExpect(status().isOk())
                .andExpect(jsonPath("$..azione.id", hasItem(azione.toString())));

        come(banco).post("/api/assistenti/azioni/{id}/conferma", null, azione)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.esito").value("ESEGUITA"));
        assertThat(stato(richiesta)).isEqualTo("PRESA_IN_CARICO");
        assertThat(avvisoAzione(azione)).isEqualTo("ESEGUITA");
        come(banco).post("/api/assistenti/azioni/{id}/annullamento", null, azione)
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("La proposta di appuntamento si conferma sempre in PICUS: dalla notifica va completata nella pagina")
    void propostaSempreInPicus() throws Exception {
        UUID richiesta = inProgrammazione();
        String token = collega(banco);

        String corpo = assistente.strumentoConDomande(token, "proponi_appuntamento",
                        json(Map.of("richiesta", richiesta.toString(), "data_ora", "2030-04-10T09:30")), "")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<String>read(corpo, "$.result.structuredContent.stato")).isEqualTo("IN_ATTESA");
        UUID proposta = UUID.fromString(JsonPath.read(corpo, "$.result.structuredContent.azione"));

        come(banco).get("/api/assistenti/account").andExpect(jsonPath("$.daConfermare[0].completa").value(true));
        come(banco).post("/api/assistenti/azioni/{id}/conferma", null, proposta)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.esito").value("NON_CONFERMABILE"));
        come(banco).post("/api/assistenti/azioni/{id}/annullamento", null, proposta)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.esito").value("ANNULLATA"));
        assertThat(avvisoAzione(proposta)).isEqualTo("ANNULLATA");
    }

    @Test
    @DisplayName("Senza il permesso delle azioni lo strumento chiede il permesso e non prepara nulla")
    void senzaPermessoDelleAzioni() throws Exception {
        UUID richiesta = invia();
        String token = assistente.collega(come(banco), LETTURA).accesso();

        assistente.strumento(token, "prendi_in_carico", json(Map.of("richiesta", richiesta.toString())))
                .andExpect(status().isForbidden())
                .andExpect(header().string("WWW-Authenticate", containsString("insufficient_scope")));
        assertThat(jdbc.queryForObject("select count(*) from agenti_azioni", Integer.class)).isZero();
        assertThat(jdbc.queryForList("""
                select esito || ':' || risorsa from registro_operazioni
                where account_id = ? and operazione = 'ASSISTENTE_STRUMENTO'
                """, String.class, banco)).containsExactly("NEGATA:prendi_in_carico");
    }

    @Test
    @DisplayName("Un'azione si vede e si conferma solo dall'account che l'ha chiesta e dallo stesso collegamento")
    void soloDellAccount() throws Exception {
        UUID richiesta = invia();
        UUID azione = prepara(collega(banco), "prendi_in_carico", Map.of("richiesta", richiesta.toString()));

        pagina(opt, azione).andExpect(status().isNotFound());
        conferma(opt, azione, Map.of()).andExpect(status().isNotFound());
        annulla(opt, azione).andExpect(status().isNotFound());
        pagina(operatore, UUID.randomUUID()).andExpect(status().isNotFound());

        String altroCollegamento = collega(banco);
        assistente.strumento(altroCollegamento, "esito_azione", json(Map.of("azione", azione.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.isError").value(true));
        assertThat(stato(richiesta)).isEqualTo("CREATA");
    }

    @Test
    @DisplayName("Scaduta, con l'assistente scollegato o con il ruolo spento l'azione non si conferma; si annulla")
    void nonConfermabile() throws Exception {
        UUID richiesta = invia();
        String token = collega(banco);
        UUID scaduta = prepara(token, "prendi_in_carico", Map.of("richiesta", richiesta.toString()));
        UUID scollegata = prepara(token, "prendi_in_carico", Map.of("richiesta", richiesta.toString()));

        jdbc.update("""
                update agenti_azioni set creata_il = creata_il - interval '20 minutes',
                       scade_il = scade_il - interval '20 minutes' where id = ?
                """, scaduta);
        pagina(banco, scaduta).andExpect(status().isOk()).andExpect(content().string(containsString("Scaduta")));
        conferma(banco, scaduta, Map.of()).andExpect(status().isConflict());
        assertThat(JsonPath.<String>read(esito(token, scaduta), "$.result.structuredContent.stato"))
                .isEqualTo("SCADUTA");

        String collegamento = jdbc.queryForObject("""
                select id from agenti_collegamenti where account_id = ? and revocato_il is null
                """, String.class, banco);
        come(banco).delete("/api/assistenti/collegamenti/{id}", collegamento).andExpect(status().isNoContent());
        pagina(banco, scollegata).andExpect(status().isOk())
                .andExpect(content().string(containsString("è stato scollegato")));
        conferma(banco, scollegata, Map.of()).andExpect(status().isConflict());
        annulla(banco, scollegata).andExpect(status().isSeeOther());
        pagina(banco, scollegata).andExpect(status().isOk())
                .andExpect(content().string(containsString("Annullata")));
        assertThat(jdbc.queryForObject("select stato from agenti_azioni where id = ?", String.class, scollegata))
                .isEqualTo("ANNULLATA");
        assertThat(stato(richiesta)).isEqualTo("CREATA");

        UUID comunicazione = comunica();
        UUID spenta = prepara(collega(operatore), "conferma_lettura",
                Map.of("comunicazione", comunicazione.toString()));
        imposta("OPERATORE", false);
        pagina(operatore, spenta).andExpect(status().isOk())
                .andExpect(content().string(containsString("ha spento gli assistenti AI")));
        conferma(operatore, spenta, Map.of()).andExpect(status().isConflict());
        assertThat(confermataIl(comunicazione, operatore)).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Con l'assistente disattivato o tolto dal Banco l'azione già preparata non si conferma ma si annulla; "
            + "riammesso, si conferma di nuovo")
    void assistenteDisattivatoDopoLaPreparazione(boolean tolto) throws Exception {
        UUID richiesta = invia();
        String token = collega(banco);
        UUID azione = prepara(token, "prendi_in_carico", Map.of("richiesta", richiesta.toString()));
        UUID daAnnullare = prepara(token, "prendi_in_carico", Map.of("richiesta", richiesta.toString()));

        if (tolto) {
            come(banco).delete("/api/assistenti/impostazioni/domini/{host}", DOMINIO)
                    .andExpect(status().is2xxSuccessful());
        } else {
            come(banco).put("/api/assistenti/impostazioni/ammessi/{host}", "{\"attivo\": false}", DOMINIO)
                    .andExpect(status().is2xxSuccessful());
        }

        pagina(banco, azione).andExpect(status().isOk())
                .andExpect(content().string(containsString("Il Banco ha disattivato")));
        conferma(banco, azione, Map.of()).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select stato from agenti_azioni where id = ?", String.class, azione))
                .isEqualTo("IN_ATTESA");
        assertThat(stato(richiesta)).isEqualTo("CREATA");
        annulla(banco, daAnnullare).andExpect(status().isSeeOther());

        if (tolto) {
            come(banco).post("/api/assistenti/impostazioni/domini", "{\"dominio\": \"" + DOMINIO + "\"}")
                    .andExpect(status().isOk());
        } else {
            come(banco).put("/api/assistenti/impostazioni/ammessi/{host}", "{\"attivo\": true}", DOMINIO)
                    .andExpect(status().is2xxSuccessful());
        }
        conferma(banco, azione, Map.of()).andExpect(status().isSeeOther());
        assertThat(stato(richiesta)).isEqualTo("PRESA_IN_CARICO");
    }

    @Test
    @DisplayName("Il dominio disattivato dopo la lettura iniziale impedisce la presa in carico")
    void dominioDisattivatoPrimaDiAvviare() throws Exception {
        UUID richiesta = invia();
        UUID azione = prepara(collega(banco), "prendi_in_carico", Map.of("richiesta", richiesta.toString()));

        // Transazione distinta, dopo il controllo della vista: il Banco spegne solo questo assistente.
        var modifica = new TransactionTemplate(transazioni);
        modifica.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Mockito.doAnswer(chiamata -> {
            modifica.executeWithoutResult(tx -> assertThat(jdbc.update(
                    "update agenti_client_ammessi set attivo = false where host = ?", DOMINIO)).isOne());
            return chiamata.callRealMethod();
        }).when(archivio).avvia(Mockito.eq(azione), Mockito.eq(banco), Mockito.eq(RuoloUtente.BANCO),
                Mockito.eq(DOMINIO), Mockito.any());

        conferma(banco, azione, Map.of()).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select stato from agenti_azioni where id = ?", String.class, azione))
                .isEqualTo("IN_ATTESA");
        assertThat(stato(richiesta)).isEqualTo("CREATA");
    }

    @Test
    @DisplayName("Lo spegnimento salvato dopo la lettura iniziale impedisce la presa in carico")
    void spegnimentoPrimaDiAvviare() throws Exception {
        UUID richiesta = invia();
        UUID azione = prepara(collega(banco), "prendi_in_carico", Map.of("richiesta", richiesta.toString()));

        // Il Banco salva in una transazione distinta, dopo il controllo della vista e prima dell'UPDATE.
        var modifica = new TransactionTemplate(transazioni);
        modifica.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Mockito.doAnswer(chiamata -> {
            modifica.executeWithoutResult(tx -> assertThat(jdbc.update("""
                    update agenti_ruoli set attivi = false, versione_record = versione_record + 1
                    where ruolo = 'BANCO' and attivi
                    """)).isOne());
            return chiamata.callRealMethod();
        }).when(archivio).avvia(Mockito.eq(azione), Mockito.eq(banco), Mockito.eq(RuoloUtente.BANCO),
                Mockito.eq(DOMINIO), Mockito.any());

        conferma(banco, azione, Map.of()).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select attivi from agenti_ruoli where ruolo = 'BANCO'", Boolean.class))
                .isFalse();
        assertThat(jdbc.queryForObject("select stato from agenti_azioni where id = ?", String.class, azione))
                .isEqualTo("IN_ATTESA");
        assertThat(stato(richiesta)).isEqualTo("CREATA");
    }

    @Test
    @DisplayName("L'operatore risponde a una richiesta di disponibilità, conferma una lettura e segna le notifiche")
    void azioniDellOperatore() throws Exception {
        UUID richiesta = presaInCarico();
        UUID contatto = contatta(richiesta);
        UUID comunicazione = comunica();
        String token = collega(operatore);

        assertThat(nomiStrumenti(token)).contains("rispondi_disponibilita", "conferma_lettura", "dai_assenso",
                "proponi_appuntamento", "segna_notifiche_lette", "esito_azione")
                .doesNotContain("prendi_in_carico", "promemoria_lettura");

        UUID risposta = prepara(token, "rispondi_disponibilita",
                Map.of("contatto", contatto.toString(), "risposta", "DISPONIBILE"));
        pagina(operatore, risposta).andExpect(status().isOk())
                .andExpect(content().string(containsString("Dare la tua disponibilità?")));
        conferma(operatore, risposta, Map.of()).andExpect(status().isSeeOther());
        assertThat(jdbc.queryForObject("select esito from richieste_contatti_disponibilita where id = ?",
                String.class, contatto)).isEqualTo("DISPONIBILE");

        UUID lettura = prepara(token, "conferma_lettura", Map.of("comunicazione", comunicazione.toString()));
        assertThat(confermataIl(comunicazione, operatore)).isNull();
        pagina(operatore, lettura).andExpect(content().string(containsString("Riunione Canarino")));
        assertNessunCanarino();
        conferma(operatore, lettura, Map.of()).andExpect(status().isSeeOther());
        assertThat(confermataIl(comunicazione, operatore)).isNotNull();
        assistente.strumento(token, "conferma_lettura", json(Map.of("comunicazione", comunicazione.toString())))
                .andExpect(jsonPath("$.result.isError").value(true));

        // segnare le notifiche come lette non si conferma: parte subito e resta nel registro
        String segnate = chiama(token, "segna_notifiche_lette", Map.of());
        assertThat(JsonPath.<String>read(segnate, "$.result.structuredContent.stato")).isEqualTo("ESEGUITA");
        assertThat(JsonPath.<String>read(segnate, "$.result.structuredContent.esito")).contains("segnat");
        assertThat(jdbc.queryForObject("""
                select count(*) from registro_operazioni
                where account_id = ? and operazione = 'ASSISTENTE_AZIONE_CONFERMATA' and risorsa = ?
                """, Integer.class, operatore, JsonPath.<String>read(segnate, "$.result.structuredContent.azione")))
                .isEqualTo(1);
        assistente.strumento(token, "segna_notifiche_lette", json(Map.of()))
                .andExpect(jsonPath("$.result.isError").value(true))
                .andExpect(jsonPath("$.result.content[0].text").value("Non ci sono notifiche da leggere."));

        assertNessunCanarino();
    }

    @Test
    @DisplayName("Il Banco propone l'appuntamento scrivendo il luogo in PICUS, l'operatore dà l'assenso; il luogo "
            + "non torna all'assistente")
    void propostaEAssenso() throws Exception {
        UUID richiesta = inProgrammazione();
        String perBanco = collega(banco);

        assistente.strumento(perBanco, "proponi_appuntamento",
                        json(Map.of("richiesta", richiesta.toString(), "data_ora", "2020-01-01T10:00")))
                .andExpect(jsonPath("$.result.isError").value(true));
        UUID proposta = prepara(perBanco, "proponi_appuntamento",
                Map.of("richiesta", richiesta.toString(), "data_ora", "2030-04-10T09:30"));
        pagina(banco, proposta).andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"luogo\"")))
                .andExpect(content().string(containsString("name=\"preferenze\"")));

        conferma(banco, proposta, Map.of("preferenze", PREFERENZE))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("aria-invalid=\"true\"")))
                .andExpect(content().string(containsString(PREFERENZE)));
        assertThat(JsonPath.<String>read(esito(perBanco, proposta), "$.result.structuredContent.stato"))
                .as("un campo da correggere lascia l'azione da confermare").isEqualTo("DA_CONFERMARE");
        conferma(banco, proposta, Map.of("luogo", LUOGO, "preferenze", PREFERENZE))
                .andExpect(status().isSeeOther());
        assertThat(jdbc.queryForObject("select luogo from richieste_proposte where richiesta_id = ?", String.class,
                richiesta)).isEqualTo(LUOGO);
        esito(perBanco, proposta);

        String perOperatore = collega(operatore);
        UUID assenso = prepara(perOperatore, "dai_assenso", Map.of("richiesta", richiesta.toString()));
        pagina(operatore, assenso).andExpect(status().isOk())
                .andExpect(content().string(containsString(LUOGO)));
        conferma(operatore, assenso, Map.of()).andExpect(status().isSeeOther());
        assertThat(jdbc.queryForObject("""
                select accettata_il is not null from richieste_proposte where richiesta_id = ? and numero = 1
                """, Boolean.class, richiesta)).isTrue();
        esito(perOperatore, assenso);
        assistente.strumento(perOperatore, "dai_assenso", json(Map.of("richiesta", richiesta.toString())))
                .andExpect(jsonPath("$.result.isError").value(true));

        assertNessunCanarino();
    }

    @Test
    @DisplayName("Il promemoria di lettura parte una volta al giorno: il secondo non riesce e lo dice")
    void promemoriaUnaVoltaAlGiorno() throws Exception {
        UUID comunicazione = comunica();
        String token = collega(banco);

        UUID primo = prepara(token, "promemoria_lettura", Map.of("comunicazione", comunicazione.toString()));
        pagina(banco, primo).andExpect(content().string(containsString("Riunione Canarino")));
        assertNessunCanarino();
        conferma(banco, primo, Map.of()).andExpect(status().isSeeOther());
        assertThat(JsonPath.<String>read(esito(token, primo), "$.result.structuredContent.esito"))
                .isEqualTo("Promemoria inviato a 2 destinatari.");

        UUID secondo = prepara(token, "promemoria_lettura", Map.of("comunicazione", comunicazione.toString()));
        conferma(banco, secondo, Map.of()).andExpect(status().isConflict());
        String esito = esito(token, secondo);
        assertThat(JsonPath.<String>read(esito, "$.result.structuredContent.stato")).isEqualTo("NON_RIUSCITA");
        assertThat(JsonPath.<String>read(esito, "$.result.structuredContent.esito")).contains("24 ore");
    }

    @Test
    @DisplayName("Senza il token CSRF della pagina la conferma è respinta; oltre 20 azioni in attesa non se ne "
            + "preparano altre; dopo 30 giorni le azioni si cancellano a lotti")
    void csrfLimiteEPulizia() throws Exception {
        UUID richiesta = invia();
        String token = collega(banco);
        UUID azione = prepara(token, "prendi_in_carico", Map.of("richiesta", richiesta.toString()));

        come(banco).esegui(MockMvcRequestBuilders.post("/assistenti/azioni/{id}/conferma", azione)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(status().isForbidden());
        assertThat(stato(richiesta)).isEqualTo("CREATA");

        for (int i = 1; i < PreparazioneAzioni.MASSIMO_IN_ATTESA; i++) {
            prepara(token, "prendi_in_carico", Map.of("richiesta", richiesta.toString()));
        }
        assistente.strumento(token, "prendi_in_carico", json(Map.of("richiesta", richiesta.toString())))
                .andExpect(jsonPath("$.result.isError").value(true));
        assertThat(jdbc.queryForObject("select count(*) from agenti_azioni", Integer.class))
                .isEqualTo(PreparazioneAzioni.MASSIMO_IN_ATTESA);

        jdbc.update("""
                update agenti_azioni set creata_il = creata_il - interval '31 days',
                       scade_il = scade_il - interval '31 days' where id <> ?
                """, azione);
        Instant limite = Instant.now().minus(Duration.ofDays(30));
        assertThat(archivio.eliminaPrimaDi(limite, 15)).isEqualTo(15);
        assertThat(archivio.eliminaPrimaDi(limite, 15)).isEqualTo(4);
        assertThat(jdbc.queryForList("select id from agenti_azioni", UUID.class)).containsExactly(azione);
    }

    @Test
    @DisplayName("Se fallisce il salvataggio di ESEGUITA la presa in carico viene annullata e il link resta consumato")
    void esitoEdEffettoAtomici() throws Exception {
        UUID richiesta = invia();
        String token = collega(banco);
        UUID azione = prepara(token, "prendi_in_carico", Map.of("richiesta", richiesta.toString()));
        // La scrittura di IN_CORSO e quella di NON_RIUSCITA restano possibili.
        jdbc.execute("alter table agenti_azioni add constraint ck_prova_esito check (stato <> 'ESEGUITA') not valid");
        try {
            conferma(banco, azione, Map.of()).andExpect(status().isInternalServerError());
        } finally {
            jdbc.execute("alter table agenti_azioni drop constraint ck_prova_esito");
        }
        assertThat(stato(richiesta)).isEqualTo("CREATA");
        String esito = esito(token, azione);
        assertThat(JsonPath.<String>read(esito, "$.result.structuredContent.stato")).isEqualTo("NON_RIUSCITA");
        assertThat(JsonPath.<Object>read(esito, "$.result.structuredContent.conferma")).isNull();
        conferma(banco, azione, Map.of()).andExpect(status().isConflict());
        assertThat(stato(richiesta)).isEqualTo("CREATA");
    }

    @Test
    @DisplayName("La conferma dopo il ritiro conserva l’avviso di risposta tardiva e il rifiuto una volta sola")
    void rispostaDopoRitiro() throws Exception {
        UUID richiesta = presaInCarico();
        UUID contatto = contatta(richiesta);
        String token = collega(operatore);
        UUID azione = prepara(token, "rispondi_disponibilita",
                Map.of("contatto", contatto.toString(), "risposta", "DISPONIBILE"));
        come(banco).post("/api/richieste/{id}/contatti/{contatto}/ritiro", null, richiesta, contatto)
                .andExpect(status().isOk());

        conferma(operatore, azione, Map.of()).andExpect(status().isConflict());
        conferma(operatore, azione, Map.of()).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("""
                select count(*) from comunicazioni_avvisi_operativi
                where contatto_id = ? and tipo = 'RISPOSTA_TARDIVA'
                """, Integer.class, contatto)).isOne();
        assertThat(jdbc.queryForObject("select esito from richieste_contatti_disponibilita where id = ?",
                String.class, contatto)).isEqualTo("RITIRATO");
        assertThat(JsonPath.<String>read(esito(token, azione), "$.result.structuredContent.stato"))
                .isEqualTo("NON_RIUSCITA");
    }

    @Test
    @DisplayName("Se anche la registrazione del fallimento si interrompe, la conferma torna disponibile")
    void interruzioneDopoAvvio() throws Exception {
        UUID richiesta = invia();
        UUID azione = prepara(collega(banco), "prendi_in_carico", Map.of("richiesta", richiesta.toString()));
        jdbc.execute("""
                alter table agenti_azioni add constraint ck_prova_interruzione
                check (stato not in ('ESEGUITA', 'NON_RIUSCITA')) not valid
                """);
        try {
            conferma(banco, azione, Map.of()).andExpect(status().isInternalServerError());
        } finally {
            jdbc.execute("alter table agenti_azioni drop constraint ck_prova_interruzione");
        }
        assertThat(stato(richiesta)).isEqualTo("CREATA");
        assertThat(jdbc.queryForObject("select stato from agenti_azioni where id = ?", String.class, azione))
                .isEqualTo("IN_ATTESA");
        conferma(banco, azione, Map.of()).andExpect(status().isSeeOther());
        assertThat(stato(richiesta)).isEqualTo("PRESA_IN_CARICO");
    }

    @Test
    @DisplayName("Con 19 azioni in attesa soltanto una di due preparazioni concorrenti occupa il ventesimo posto")
    void limiteConcorrente() throws Exception {
        UUID richiesta = invia();
        String token = collega(banco);
        Map<String, Object> datiRichiesta = Map.of("richiesta", richiesta.toString());
        for (int i = 0; i < PreparazioneAzioni.MASSIMO_IN_ATTESA - 1; i++) {
            prepara(token, "prendi_in_carico", datiRichiesta);
        }
        CyclicBarrier partenza = new CyclicBarrier(2);
        Callable<String> ultima = () -> {
            partenza.await(10, TimeUnit.SECONDS);
            return assistente.strumento(token, "prendi_in_carico", json(datiRichiesta))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        };
        try (var esecutore = Executors.newFixedThreadPool(2)) {
            var prima = esecutore.submit(ultima);
            var seconda = esecutore.submit(ultima);
            var risposteFinali = List.of(prima.get(15, TimeUnit.SECONDS), seconda.get(15, TimeUnit.SECONDS));
            assertThat(risposteFinali).filteredOn(r -> r.contains("IN_ATTESA")).hasSize(1);
            assertThat(risposteFinali).filteredOn(r -> r.contains("20 azioni da confermare")).hasSize(1);
        }
        assertThat(archivio.inAttesaDi(banco, Instant.now())).hasSize(PreparazioneAzioni.MASSIMO_IN_ATTESA);
        assertThat(stato(richiesta)).isEqualTo("CREATA");
    }

    @Test
    @DisplayName("#611 · La OPT prepara, annulla e conferma una lettura: il solo collegamento non cambia nulla, "
            + "l'esito coincide con il registro")
    void azioniDellaOpt() throws Exception {
        UUID comunicazione = comunica();
        String token = collega(opt);

        assertThat(nomiStrumenti(token)).contains("conferma_lettura", "rispondi_disponibilita", "dai_assenso",
                "proponi_appuntamento", "segna_notifiche_lette", "esito_azione")
                .doesNotContain("prendi_in_carico", "promemoria_lettura");
        assertThat(jdbc.queryForObject("select count(*) from agenti_azioni", Integer.class))
                .as("collegarsi e leggere gli strumenti non prepara azioni").isZero();
        assertThat(operazioniAzioni(opt)).isEmpty();
        assertThat(confermataIl(comunicazione, opt)).isNull();

        UUID annullata = prepara(token, "conferma_lettura", Map.of("comunicazione", comunicazione.toString()));
        annulla(opt, annullata).andExpect(status().isSeeOther());
        assertThat(JsonPath.<String>read(esito(token, annullata), "$.result.structuredContent.stato"))
                .isEqualTo("ANNULLATA");
        assertThat(confermataIl(comunicazione, opt)).as("l'annullamento non conferma la lettura").isNull();
        conferma(opt, annullata, Map.of()).andExpect(status().isConflict());

        UUID confermata = prepara(token, "conferma_lettura", Map.of("comunicazione", comunicazione.toString()));
        assertThat(confermataIl(comunicazione, opt)).as("preparare non conferma la lettura").isNull();
        conferma(opt, confermata, Map.of()).andExpect(status().isSeeOther());
        assertThat(confermataIl(comunicazione, opt)).isNotNull();
        assertThat(confermataIl(comunicazione, operatore)).as("l'altro destinatario non cambia").isNull();
        assertThat(JsonPath.<String>read(esito(token, confermata), "$.result.structuredContent.stato"))
                .isEqualTo("ESEGUITA");

        assertThat(operazioniAzioni(opt)).containsExactly(
                "ASSISTENTE_AZIONE_ANNULLATA:RIUSCITA:" + annullata,
                "ASSISTENTE_AZIONE_CONFERMATA:CONFLITTO:" + annullata,
                "ASSISTENTE_AZIONE_CONFERMATA:RIUSCITA:" + confermata);
        assertNessunCanarino();
    }

    @Test
    @DisplayName("#611 · Due conferme simultanee della stessa azione da due sessioni: una riesce, l'altra no, "
            + "e la richiesta è presa in carico una volta sola")
    void confermeSimultanee() throws Exception {
        UUID richiesta = invia();
        String token = collega(banco);
        UUID azione = prepara(token, "prendi_in_carico", Map.of("richiesta", richiesta.toString()));
        SessioneDiProva primaScheda = come(banco);
        SessioneDiProva secondaScheda = accesso.accedi(banco);

        // I due tentativi si incontrano dentro la conferma, subito prima del passaggio che acquisisce l'azione:
        // nessuno dei due la avvia finché entrambi non sono arrivati lì.
        CyclicBarrier allAvvio = new CyclicBarrier(2);
        AtomicInteger arrivati = new AtomicInteger();
        Mockito.doAnswer(chiamata -> {
            arrivati.incrementAndGet();
            allAvvio.await(10, TimeUnit.SECONDS);
            return chiamata.callRealMethod();
        }).when(archivio).avvia(Mockito.eq(azione), Mockito.eq(banco), Mockito.eq(RuoloUtente.BANCO),
                Mockito.eq(DOMINIO), Mockito.any());

        var stati = ComandiSimultanei.esegui(
                () -> statoConferma(primaScheda, azione), () -> statoConferma(secondaScheda, azione));

        assertThat(arrivati).as("entrambe le conferme raggiungono insieme l'avvio dell'azione").hasValue(2);
        assertThat(allAvvio.isBroken()).as("la barriera all'avvio non è scaduta").isFalse();
        assertThat(stati).as("una conferma accolta e un conflitto").containsExactlyInAnyOrder(200, 409);
        assertThat(stato(richiesta)).as("stato dopo le due conferme").isEqualTo("PRESA_IN_CARICO");
        assertThat(preseInCarico(richiesta)).as("l'effetto sul dominio avviene una volta").isOne();
        assertThat(operazioniAzioni(banco)).as("entrambi i tentativi nel registro").containsExactlyInAnyOrder(
                "ASSISTENTE_AZIONE_CONFERMATA:RIUSCITA:" + azione,
                "ASSISTENTE_AZIONE_CONFERMATA:CONFLITTO:" + azione);
        assertThat(JsonPath.<String>read(esito(token, azione), "$.result.structuredContent.stato"))
                .as("esito dell'assistente").isEqualTo("ESEGUITA");
        assertThat(avvisoAzione(azione)).as("esito nella notifica").isEqualTo("ESEGUITA");
    }

    private static int statoConferma(SessioneDiProva scheda, UUID azione) throws Exception {
        return scheda.post("/api/assistenti/azioni/{id}/conferma", null, azione)
                .andReturn().getResponse().getStatus();
    }

    @Test
    @DisplayName("#611 · Se la richiesta è presa in carico in PICUS dopo la preparazione, la conferma non la ripete "
            + "e l'esito lo dice")
    void datiCambiatiDuranteLAttesa() throws Exception {
        UUID richiesta = invia();
        String token = collega(banco);
        UUID azione = prepara(token, "prendi_in_carico", Map.of("richiesta", richiesta.toString()));

        come(banco).post("/api/richieste/{id}/presa-in-carico", null, richiesta).andExpect(status().isOk());
        conferma(banco, azione, Map.of()).andExpect(status().isConflict());

        String conflitto = "ASSISTENTE_AZIONE_CONFERMATA:CONFLITTO:" + azione;
        assertThat(operazioniAzioni(banco)).as("registro dopo la prima conferma").containsExactly(conflitto);
        assertThat(stato(richiesta)).isEqualTo("PRESA_IN_CARICO");
        assertThat(preseInCarico(richiesta)).isOne();
        String esito = esito(token, azione);
        assertThat(JsonPath.<String>read(esito, "$.result.structuredContent.stato")).isEqualTo("NON_RIUSCITA");
        conferma(banco, azione, Map.of()).andExpect(status().isConflict());
        assertThat(operazioniAzioni(banco)).as("registro dopo il nuovo tentativo")
                .containsExactly(conflitto, conflitto);
        assertThat(preseInCarico(richiesta)).as("il nuovo tentativo non ripete l'effetto").isOne();
        assertNessunCanarino();
    }

    // ------------------------------------------------------------------ assistente

    private String collega(UUID account) throws Exception {
        return assistente.collega(come(account), LETTURA, AZIONI).accesso();
    }

    private List<String> nomiStrumenti(String token) throws Exception {
        String corpo = assistente.strumenti(token).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(corpo, "$.result.tools[*].name");
    }

    /** Chiamata da un client che sa chiedere: PICUS risponde con la domanda di conferma. */
    private String domanda(String token, String nome, String argomenti, String altri) throws Exception {
        String corpo = assistente.strumentoConDomande(token, nome, argomenti, altri)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<String>read(corpo, "$.result.resultType")).as(corpo).isEqualTo("input_required");
        risposte.add(corpo);
        return corpo;
    }

    /** Seconda chiamata con la risposta dell'utente alla domanda e lo stato ricevuto. */
    private String risposta(String token, String nome, String argomenti, String stato, boolean si) throws Exception {
        String corpo = assistente.strumentoConDomande(token, nome, argomenti, altri(stato, si))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        risposte.add(corpo);
        return corpo;
    }

    private static String altri(String stato, boolean si) {
        return "\"inputResponses\":{\"conferma\":{\"action\":\"accept\",\"content\":{\"conferma\":" + si
                + "}}},\"requestState\":\"" + stato + "\",";
    }

    /** Prepara un'azione e controlla la risposta: in attesa, con il link della pagina di conferma. */
    private UUID prepara(String token, String nome, Map<String, Object> argomenti) throws Exception {
        String corpo = chiama(token, nome, argomenti);
        assertThat(JsonPath.<String>read(corpo, "$.result.structuredContent.stato")).isEqualTo("IN_ATTESA");
        UUID azione = UUID.fromString(JsonPath.read(corpo, "$.result.structuredContent.azione"));
        assertThat(URI.create(JsonPath.read(corpo, "$.result.structuredContent.conferma")).getPath())
                .isEqualTo("/assistenti/azioni/" + azione);
        return azione;
    }

    private String esito(String token, UUID azione) throws Exception {
        return chiama(token, "esito_azione", Map.of("azione", azione.toString()));
    }

    private String chiama(String token, String nome, Map<String, Object> argomenti) throws Exception {
        String corpo = assistente.strumento(token, nome, json(argomenti))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<List<Boolean>>read(corpo, "$..isError")).as("%s: %s", nome, corpo)
                .doesNotContain(true);
        risposte.add(corpo);
        return corpo;
    }

    /**
     * @return {@code null} se la notifica dell'azione è ancora aperta, altrimenti il suo esito; la notifica deve
     *         esistere
     */
    private String avvisoAzione(UUID azione) {
        return jdbc.queryForObject("select azione_esito from comunicazioni_avvisi_operativi where azione_id = ?",
                String.class, azione);
    }

    /** Passaggi della richiesta allo stato «presa in carico» registrati dal modulo richieste. */
    private int preseInCarico(UUID richiesta) {
        return jdbc.queryForObject("""
                select count(*) from richieste_transizioni where richiesta_id = ? and stato_a = 'PRESA_IN_CARICO'
                """, Integer.class, richiesta);
    }

    /** Voci del registro delle azioni dell'account come "operazione:esito:azione", nell'ordine di scrittura. */
    private List<String> operazioniAzioni(UUID account) {
        return jdbc.queryForList("""
                select operazione || ':' || esito || ':' || coalesce(risorsa, '') from registro_operazioni
                where account_id = ? and operazione like 'ASSISTENTE_AZIONE_%' order by id
                """, String.class, account);
    }

    private void assertNessunCanarino() {
        assertThat(risposte).isNotEmpty();
        for (String risposta : risposte) {
            assertThat(risposta.toLowerCase(Locale.ROOT)).as(risposta).doesNotContain("canar");
        }
    }

    // ------------------------------------------------------------------ pagina di conferma

    private ResultActions pagina(UUID account, UUID azione) throws Exception {
        return come(account).get("/assistenti/azioni/{id}", azione);
    }

    private ResultActions conferma(UUID account, UUID azione, Map<String, String> campi) throws Exception {
        MockHttpServletRequestBuilder richiesta = MockMvcRequestBuilders.post("/assistenti/azioni/{id}/conferma",
                azione).contentType(MediaType.APPLICATION_FORM_URLENCODED).param("_csrf", csrf(account, azione));
        campi.forEach(richiesta::param);
        return come(account).esegui(richiesta);
    }

    private ResultActions annulla(UUID account, UUID azione) throws Exception {
        return come(account).esegui(MockMvcRequestBuilders.post("/assistenti/azioni/{id}/annullamento", azione)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("_csrf", csrf(account, azione)));
    }

    /**
     * Il token CSRF come lo trova il browser, nei moduli della pagina dell'azione. Una pagina senza moduli (azione
     * conclusa, di un altro account o inesistente) non ne ha: si chiede alla sessione, come fa lo script delle API.
     */
    private String csrf(UUID account, UUID azione) throws Exception {
        Matcher trovato = CSRF.matcher(pagina(account, azione).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
        if (trovato.find()) {
            return trovato.group(1);
        }
        return JsonPath.read(come(account).get("/api/auth/csrf").andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(), "$.token");
    }

    // ------------------------------------------------------------------ pratiche

    private String stato(UUID richiesta) {
        return jdbc.queryForObject("select stato from richieste where id = ?", String.class, richiesta);
    }

    private Object confermataIl(UUID comunicazione, UUID destinatario) {
        return jdbc.queryForObject("""
                select confermata_il from comunicazioni_destinatari where comunicazione_id = ? and destinatario_id = ?
                """, Object.class, comunicazione, destinatario);
    }

    private UUID invia() throws Exception {
        String corpo = json(Map.of("misuraId", misura, "tipoDestinatario", "PERSONA", "comuneCodice", "napoli",
                "description", "Il signor Gennaro Canarinuzzo chiede aiuto per la spesa"));
        return UUID.fromString(JsonPath.read(come(opt).post("/api/richieste", corpo)
                .andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8), "$.id"));
    }

    private UUID presaInCarico() throws Exception {
        UUID richiesta = invia();
        come(banco).post("/api/richieste/{id}/presa-in-carico", null, richiesta).andExpect(status().isOk());
        return richiesta;
    }

    private UUID contatta(UUID richiesta) throws Exception {
        return UUID.fromString(JsonPath.read(come(banco).post("/api/richieste/{id}/contatti",
                        json(Map.of("erogatoreId", operatore.toString(), "ambito", "STESSO_COMUNE")), richiesta)
                .andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8), "$.id"));
    }

    private UUID inProgrammazione() throws Exception {
        UUID richiesta = presaInCarico();
        UUID contatto = contatta(richiesta);
        come(operatore).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": true}", contatto)
                .andExpect(status().isOk());
        come(banco).post("/api/contatti-disponibilita/{id}/assegnazione", null, contatto)
                .andExpect(status().isOk());
        return richiesta;
    }

    private UUID comunica() throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("titolo", "Riunione Canarino");
        corpo.put("contenuto", "Testo Canarino riservato");
        corpo.put("destinatariTipo", "GRUPPO_OPT_E_OPERATORI");
        corpo.put("gruppo", List.of(opt.toString(), operatore.toString()));
        return UUID.fromString(JsonPath.read(come(banco).post("/api/comunicazioni", json(corpo))
                .andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8), "$.id"));
    }

    private void imposta(String ruolo, boolean attivi) throws Exception {
        String letto = come(banco).get("/api/assistenti/impostazioni/ruoli/{r}", ruolo)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        int versione = JsonPath.read(letto, "$.versioneRecord");
        come(banco).put("/api/assistenti/impostazioni/ruoli/{r}",
                        "{\"attivi\": " + attivi + ", \"versioneRecord\": " + versione + "}", ruolo)
                .andExpect(status().isOk());
    }

    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }

    private static String json(Object corpo) {
        return JSON.writeValueAsString(corpo);
    }
}
