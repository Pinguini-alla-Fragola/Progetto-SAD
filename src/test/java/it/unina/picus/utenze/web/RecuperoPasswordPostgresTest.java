package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import it.unina.picus.shared.IntegrazionePostgresql;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.attoparser.ParseException;
import org.attoparser.config.ParseConfiguration;
import org.attoparser.dom.DOMMarkupParser;
import org.attoparser.dom.Document;
import org.attoparser.dom.Element;
import org.attoparser.dom.INestableNode;
import org.attoparser.dom.INode;
import org.attoparser.dom.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.PostaDiProva;
import it.unina.picus.utenze.interno.applicazione.AvvisoSicurezza;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.RichiestaRecuperoPassword;

/*
Recupero autonomo della password (US #33) e nuovo accesso, verificati dal task #162 con la catena di Spring
Security reale e PostgreSQL reale. Ogni test parte da righe di utenze_account e percorre le stesse chiamate del
browser: POST /api/auth/recupera, pagina /recupera#token=... con la verifica POST /api/auth/recupera/verifica,
POST /api/auth/recupera/conferma e login JSON.

Il contesto ha due sostituti, entrambi fake scritti a mano e non mock di Mockito:
- PostaDiProva, la posta di prova comune a tutti i contesti, registra le email al posto dell'SMTP: è l'unico modo per
  leggere il token in chiaro, che nel database non c'è. Può anche rifiutare l'invio per un indirizzo, come un server
  di posta in errore.
- OrologioFinto, registrato qui, fissa l'istante: la scadenza dei 15 minuti si verifica al millisecondo senza attese.
Con l'orologio fisso e l'esecutore a un solo thread il contesto è diverso da quello degli altri test di integrazione
e Spring ne avvia uno in più, sullo stesso container.

La richiesta del link lavora in secondo piano su un esecutore proprio. Qui ha un solo thread, quindi le richieste
sono elaborate in ordine: per sapere che tutte quelle precedenti sono finite (email, conferma o scarto del link) si
accoda una richiesta «sentinella» per un account attivo e si aspetta la sua email (attendiElaborazioni). Lo stesso
accade dopo ogni test, così nessun invio in ritardo finisce nella posta del test successivo.

Le fixture riproducono i dati della registrazione: le OPT hanno il profilo e gli account in attesa di
attivazione non hanno ancora una password.

La durata di 15 minuti è scritta qui come valore della storia e non letta dal codice di produzione: se cambiasse,
questi test devono fallire.
*/
@DisplayName("Recupero autonomo della password e nuovo accesso su PostgreSQL (#33, #162)")
@Import(RecuperoPasswordPostgresTest.OrologioDiProva.class)
@TestPropertySource(properties = "picus.utenze.recupero.esecutore.thread=1")
@IntegrazionePostgresql
class RecuperoPasswordPostgresTest {

    private static final String PASSWORD_VECCHIA = "Password-vecchia-1";
    private static final String PASSWORD_NUOVA = "Password-nuova-2026";

    /** Validità del link fissata dalla US #33 (AC1). */
    private static final Duration VALIDITA_DELLA_STORIA = Duration.ofMinutes(15);
    private static final Instant T0 = Instant.parse("2026-11-24T09:00:00Z");
    private static final Duration UN_MS = Duration.ofMillis(1);

    /** Hash iniziali a costo 4 per velocità; la nuova password usa il PasswordEncoder di produzione. */
    private static final BCryptPasswordEncoder BCRYPT_VELOCE = new BCryptPasswordEncoder(4);

    private static final String INVITO_NUOVA_RICHIESTA = "Richiedine uno nuovo";

    /** Il Banco che registra e revoca: i servizi controllano solo il ruolo dell'attore. */
    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private PostaDiProva posta;
    @Autowired
    private OrologioFinto orologio;
    @Autowired
    private LimitatoreAccessi limitatoreAccessi;
    @Autowired
    private RichiestaRecuperoPassword richiestaRecupero;
    @Autowired
    private AmministrazioneUtenze amministrazione;

    private record Account(UUID id, String email, String nome) { }

    @BeforeEach
    void prepara() {
        orologio.imposta(T0);
        limitatoreAccessi.azzeraTutto();
    }

    /** Nessuna richiesta di recupero resta in coda quando parte il test successivo. */
    @AfterEach
    void completaElaborazioni() throws InterruptedException {
        attendiElaborazioni();
    }

    // AC1, AC3, AC4: percorso completo per i tre ruoli

    @ParameterizedTest(name = "{0}: link via email, nuova password, accesso con la nuova e non con la vecchia")
    @ValueSource(strings = {"BANCO", "OPT", "OPERATORE"})
    void recuperoCompletoPerRuolo(String ruolo) throws Exception {
        Account account = nuovoAccount(ruolo, "ATTIVO");
        String hashPrima = hashDi(account);

        // AC1: conferma a video e un solo link inviato all'indirizzo dell'account, con il suo nome
        MvcResult richiesta = richiediRecupero(account.email());
        assertThat(richiesta.getResponse().getStatus()).isEqualTo(200);
        assertThat(messaggio(richiesta)).isEqualTo("Se l'email è registrata, ti arriva un link valido 15 minuti.");
        attendiElaborazioni();
        List<PostaDiProva.Email> ricevute = posta.recuperiConsegnati(account.email());
        assertThat(ricevute.size()).isEqualTo(1);
        assertThat(ricevute.get(0).nome()).isEqualTo(account.nome());
        String token = ricevute.get(0).token();

        // Il link apre il modulo di cambio password
        assertThat(linkValido(token)).isTrue();

        // AC3: password aggiornata e conferma del cambiamento
        MvcResult cambio = conferma(token, PASSWORD_NUOVA);
        assertThat(cambio.getResponse().getStatus()).isEqualTo(200);
        assertThat(messaggio(cambio)).isEqualTo(RecuperoPasswordController.MESSAGGIO_PASSWORD_CAMBIATA);
        assertThat(hashDi(account)).isNotEqualTo(hashPrima);

        // AC4: accesso con la nuova password, negato con la precedente
        assertThat(statoLogin(account.email(), PASSWORD_NUOVA)).isEqualTo(204);
        assertThat(statoLogin(account.email(), PASSWORD_VECCHIA)).isEqualTo(401);

        // AC3: il link non è più utilizzabile, né per cambiare password né per aprire il modulo
        MvcResult riuso = conferma(token, "Un-altra-password-99");
        assertThat(riuso.getResponse().getStatus()).isEqualTo(410);
        assertThat(messaggio(riuso)).contains(INVITO_NUOVA_RICHIESTA);
        assertThat(linkValido(token)).isFalse();
        assertThat(statoLogin(account.email(), PASSWORD_NUOVA)).isEqualTo(204);

        // Il titolare riceve l'avviso del cambio, senza link d'azione; parte in secondo piano
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(posta.avvisiA(account.email()))
                .isEqualTo(List.of(new PostaDiProva.Avviso(account.email(), AvvisoSicurezza.PASSWORD_REIMPOSTATA))));
    }

    @Test
    @DisplayName("Il cambio password con il link chiude le sessioni aperte prima, non quelle aperte dopo")
    void cambioPasswordChiudeLeSessioniPrecedenti() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        MockHttpSession primaDelCambio = sessioneDi(account.email(), PASSWORD_VECCHIA);
        assertThat(statoAvvisi(primaDelCambio)).isEqualTo(200);

        String token = richiediLinkValido(account);
        assertThat(conferma(token, PASSWORD_NUOVA).getResponse().getStatus()).isEqualTo(200);

        assertThat(statoAvvisi(primaDelCambio)).as("la sessione aperta con la vecchia password è chiusa").isEqualTo(401);
        MockHttpSession dopoIlCambio = sessioneDi(account.email(), PASSWORD_NUOVA);
        assertThat(statoAvvisi(dopoIlCambio)).isEqualTo(200);
        assertThat(statoAvvisi(dopoIlCambio)).as("la nuova sessione resta valida").isEqualTo(200);
    }

    @Test
    @DisplayName("Il link vale 15 minuti dall'emissione e nel database c'è solo l'impronta del token")
    void linkSalvatoConScadenzaEImpronta() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");

        String token = richiediLinkValido(account);

        assertThat(jdbc.queryForObject(
                "select count(*) from utenze_token_recupero_password where account_id = ?", Integer.class, account.id()))
                .isEqualTo(1);
        Timestamp scadenza = jdbc.queryForObject(
                "select scadenza from utenze_token_recupero_password where account_id = ?", Timestamp.class, account.id());
        assertThat(scadenza.toInstant()).isEqualTo(T0.plus(VALIDITA_DELLA_STORIA));
        assertThat(jdbc.queryForObject(
                "select count(*) from utenze_token_recupero_password where token_hash = ?", Integer.class, token))
                .isEqualTo(0);
        assertThat(jdbc.queryForObject(
                "select count(*) from utenze_token_recupero_password where token_hash = ?", Integer.class, sha256(token)))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("L'email scritta con maiuscole e spazi raggiunge comunque l'indirizzo dell'account")
    void emailNormalizzata() throws Exception {
        Account account = nuovoAccount("OPERATORE", "ATTIVO");

        MvcResult esito = richiediRecupero("  " + account.email().toUpperCase(Locale.ROOT) + " ");
        attendiElaborazioni();

        assertThat(esito.getResponse().getStatus()).isEqualTo(200);
        assertThat(posta.recuperiConsegnati(account.email()).size()).isEqualTo(1);
    }

    // AC2: stessa conferma e nessun link per gli account non idonei

    @Test
    @DisplayName("Email sconosciuta, revocata o in attesa: stessa risposta dell'account attivo e nessun link inviato")
    void stessaConfermaPerOgniIndirizzo() throws Exception {
        Account attivo = nuovoAccount("OPT", "ATTIVO");
        Account revocato = nuovoAccount("OPT", "REVOCATO");
        Account inAttesa = nuovoAccount("OPERATORE", "IN_ATTESA_DI_ATTIVAZIONE");
        String sconosciuta = "sconosciuta-" + UUID.randomUUID() + "@picus.test";
        assertThat(hashDi(inAttesa)).as("un account in attesa di attivazione non ha ancora una password").isNull();

        Map<String, MvcResult> casi = new LinkedHashMap<>();
        casi.put("account attivo", richiediRecupero(attivo.email()));
        casi.put("email non registrata", richiediRecupero(sconosciuta));
        casi.put("account revocato", richiediRecupero(revocato.email()));
        casi.put("account in attesa di attivazione", richiediRecupero(inAttesa.email()));
        attendiElaborazioni();

        String rispostaAttivo = casi.get("account attivo").getResponse().getContentAsString(StandardCharsets.UTF_8);
        for (Map.Entry<String, MvcResult> caso : casi.entrySet()) {
            assertThat(caso.getValue().getResponse().getStatus()).as(caso.getKey()).isEqualTo(200);
            assertThat(caso.getValue().getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .as(caso.getKey())
                    .isEqualTo(rispostaAttivo);
        }
        assertThat(posta.recuperiConsegnati(attivo.email()).size()).isEqualTo(1);
        for (String indirizzo : List.of(sconosciuta, revocato.email(), inAttesa.email())) {
            assertThat(posta.recuperiConsegnati(indirizzo)).as("email inviata a " + indirizzo).isEmpty();
            assertThat(posta.recuperiTentati(indirizzo)).as("invio tentato verso " + indirizzo).isEmpty();
        }
        for (Account nonIdoneo : List.of(revocato, inAttesa)) {
            assertThat(linkDi(nonIdoneo)).as("link creato per " + nonIdoneo.email()).isEqualTo(0);
        }
    }

    // AC5: password non conforme alla regola concordata

    static Stream<Arguments> passwordNonConformi() {
        return Stream.of(
                Arguments.of("vuota", "\"\"", "obbligatoria"),
                Arguments.of("solo spazi", "\"            \"", "obbligatoria"),
                Arguments.of("11 caratteri", "\"Abcdefghi-1\"", "almeno 12 caratteri"),
                Arguments.of("6 simboli fuori dal piano base (12 unità UTF-16)", "\"😀😀😀😀😀😀\"", "almeno 12 caratteri"),
                Arguments.of("con il nome dell'account", "\"Utente-di-fiducia-26\"", "non deve contenere il tuo nome"),
                Arguments.of("con il nome del servizio", "\"la-mia-picus-2026\"", "non deve contenere il tuo nome"),
                Arguments.of("73 byte ASCII", "\"" + "a".repeat(73) + "\"", "72 byte"),
                Arguments.of("37 caratteri da 2 byte (74 byte)", "\"" + "è".repeat(37) + "\"", "72 byte"),
                Arguments.of("numero invece di testo", "123456789012345", "Inserisci la nuova password"),
                Arguments.of("campo assente", "null", "Inserisci la nuova password"));
    }

    @ParameterizedTest(name = "{0}: 400 sul campo, password invariata e link ancora utilizzabile")
    @MethodSource("passwordNonConformi")
    void passwordNonConformeRifiutata(String caso, String nuovaPasswordJson, String cosaCorreggere) throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        String hashPrima = hashDi(account);
        String token = richiediLinkValido(account);

        MvcResult esito = mvc.perform(post("/api/auth/recupera/conferma").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\",\"nuovaPassword\":" + nuovaPasswordJson + "}"))
                .andReturn();

        assertThat(esito.getResponse().getStatus()).as(caso).isEqualTo(400);
        String corpo = esito.getResponse().getContentAsString(StandardCharsets.UTF_8);
        String suCampo = JsonPath.read(corpo, "$.campi.nuovaPassword");
        assertThat(suCampo).as(caso + ": " + suCampo).contains(cosaCorreggere);
        assertThat(hashDi(account)).as(caso).isEqualTo(hashPrima);
        assertThat(statoLogin(account.email(), PASSWORD_VECCHIA)).as(caso).isEqualTo(204);

        // Corretta la password, lo stesso link funziona
        assertThat(linkValido(token)).as(caso).isTrue();
        assertThat(conferma(token, PASSWORD_NUOVA).getResponse().getStatus()).as(caso).isEqualTo(200);
        assertThat(statoLogin(account.email(), PASSWORD_NUOVA)).as(caso).isEqualTo(204);
    }

    @ParameterizedTest(name = "password al limite della regola accettata: {0}")
    @ValueSource(strings = {
            "Dodici-car12", // esattamente 12 caratteri ASCII
            "èèèèèèèèèèèèèèèèèèèèèèèèèèèèèèèèèèèè", // 36 caratteri da 2 byte = 72 byte
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}) // 72 byte ASCII
    void passwordAlLimiteAccettata(String nuovaPassword) throws Exception {
        assertThat(nuovaPassword.codePointCount(0, nuovaPassword.length())).isGreaterThanOrEqualTo(12);
        assertThat(nuovaPassword.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(72);
        Account account = nuovoAccount("BANCO", "ATTIVO");
        String token = richiediLinkValido(account);

        assertThat(conferma(token, nuovaPassword).getResponse().getStatus()).isEqualTo(200);
        assertThat(statoLogin(account.email(), nuovaPassword)).isEqualTo(204);
    }

    // AC6 e AC1: link scaduto, già usato, inventato

    @Test
    @DisplayName("A 15 minuti meno 1 ms il link funziona ancora e cambia la password")
    void linkValidoFinoAllaScadenza() throws Exception {
        Account account = nuovoAccount("OPERATORE", "ATTIVO");
        String token = richiediLinkValido(account);

        orologio.imposta(T0.plus(VALIDITA_DELLA_STORIA).minus(UN_MS));

        assertThat(linkValido(token)).isTrue();
        assertThat(conferma(token, PASSWORD_NUOVA).getResponse().getStatus()).isEqualTo(200);
        assertThat(statoLogin(account.email(), PASSWORD_NUOVA)).isEqualTo(204);
    }

    @Test
    @DisplayName("A 15 minuti esatti il link è scaduto: password invariata e invito a una nuova richiesta")
    void linkScadutoNonCambiaLaPassword() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        String hashPrima = hashDi(account);
        String token = richiediLinkValido(account);

        orologio.imposta(T0.plus(VALIDITA_DELLA_STORIA));

        MvcResult esito = conferma(token, PASSWORD_NUOVA);
        assertThat(esito.getResponse().getStatus()).isEqualTo(410);
        assertThat(messaggio(esito)).contains(INVITO_NUOVA_RICHIESTA);
        assertThat(hashDi(account)).isEqualTo(hashPrima);
        assertThat(statoLogin(account.email(), PASSWORD_VECCHIA)).isEqualTo(204);

        // La verifica del link dice solo che non vale: la pagina propone una nuova richiesta
        assertThat(linkValido(token)).isFalse();

        // Si può chiedere subito un nuovo link, che funziona
        String nuovo = richiediLinkValido(account);
        assertThat(conferma(nuovo, PASSWORD_NUOVA).getResponse().getStatus()).isEqualTo(200);
        assertThat(statoLogin(account.email(), PASSWORD_NUOVA)).isEqualTo(204);
    }

    @Test
    @DisplayName("Link inventato o vuoto: 410 con invito a ripetere, nessuna password cambiata")
    void linkInventato() throws Exception {
        for (String token : List.of("token-inventato", "", "   ")) {
            MvcResult esito = conferma(token, PASSWORD_NUOVA);
            assertThat(esito.getResponse().getStatus()).as("token «" + token + "»").isEqualTo(410);
            assertThat(messaggio(esito)).contains(INVITO_NUOVA_RICHIESTA);
        }
        for (String token : List.of("token-inventato", "", "   ")) {
            assertThat(linkValido(token)).as("token «" + token + "»").isFalse();
        }
    }

    @Test
    @DisplayName("Token che non è un testo: 400 per formato non valido sul campo token")
    void tokenDiTipoSbagliato() throws Exception {
        MvcResult esito = mvc.perform(post("/api/auth/recupera/conferma").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":12345,\"nuovaPassword\":\"" + PASSWORD_NUOVA + "\"}"))
                .andReturn();

        assertThat(esito.getResponse().getStatus()).isEqualTo(400);
        assertThat(messaggio(esito)).isEqualTo("Formato dei dati non valido");
        String corpo = esito.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<Object>read(corpo, "$.campi.token")).isEqualTo(RecuperoPasswordController.MESSAGGIO_TOKEN);
    }

    // un solo link valido per volta

    @Test
    @DisplayName("Un nuovo link rende inutilizzabile il precedente; dopo il cambio nessun link resta aperto")
    void nuovoLinkSostituisceIlPrecedente() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        String primo = richiediLinkValido(account);
        String secondo = richiediLinkValido(account);
        assertThat(secondo).isNotEqualTo(primo);

        assertThat(linkValido(primo)).isFalse();
        assertThat(conferma(primo, PASSWORD_NUOVA).getResponse().getStatus()).isEqualTo(410);
        assertThat(statoLogin(account.email(), PASSWORD_VECCHIA)).isEqualTo(204);

        assertThat(conferma(secondo, PASSWORD_NUOVA).getResponse().getStatus()).isEqualTo(200);
        assertThat(linkAperti(account)).isEqualTo(0);
    }

    @Test
    @DisplayName("Se la posta rifiuta l'email, la risposta non cambia e resta valido il link già ricevuto")
    void invioFallitoConservaIlLinkPrecedente() throws Exception {
        Account account = nuovoAccount("BANCO", "ATTIVO");
        String ricevuto = richiediLinkValido(account);

        posta.rifiuta(account.email());
        MvcResult esito = richiediRecupero(account.email());
        attendiElaborazioni();

        assertThat(esito.getResponse().getStatus()).isEqualTo(200);
        assertThat(messaggio(esito)).isEqualTo(RecuperoPasswordController.MESSAGGIO_CONFERMA);
        List<PostaDiProva.Email> tentate = posta.recuperiRifiutati(account.email());
        assertThat(tentate.size()).isEqualTo(1);
        String nonConsegnato = tentate.get(0).token();

        assertThat(conferma(nonConsegnato, PASSWORD_NUOVA).getResponse().getStatus()).isEqualTo(410);
        assertThat(conferma(ricevuto, PASSWORD_NUOVA).getResponse().getStatus()).isEqualTo(200);
        assertThat(statoLogin(account.email(), PASSWORD_NUOVA)).isEqualTo(204);
    }

    @Test
    @DisplayName("La revoca dell'account rende inutilizzabile il link già inviato")
    void revocaInvalidaIlLink() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        String hashPrima = hashDi(account);
        String token = richiediLinkValido(account);

        amministrazione.revocaUtenzaOpt(BANCO, account.id());

        assertThat(conferma(token, PASSWORD_NUOVA).getResponse().getStatus()).isEqualTo(410);
        assertThat(linkValido(token)).isFalse();
        assertThat(hashDi(account)).isEqualTo(hashPrima);
        assertThat(statoLogin(account.email(), PASSWORD_NUOVA)).isEqualTo(401);
        assertThat(linkAperti(account)).isEqualTo(0);
    }

    @Test
    @DisplayName("Otto conferme in parallelo con lo stesso link: una sola riesce e vale solo la sua password")
    void confermeConcorrentiConLoStessoLink() throws Exception {
        Account account = nuovoAccount("OPERATORE", "ATTIVO");
        String token = richiediLinkValido(account);
        int tentativi = 8;
        ExecutorService pool = Executors.newFixedThreadPool(tentativi);
        try {
            CountDownLatch pronti = new CountDownLatch(tentativi);
            CountDownLatch via = new CountDownLatch(1);
            List<Future<Integer>> esiti = new ArrayList<>();
            for (int i = 0; i < tentativi; i++) {
                String password = PASSWORD_NUOVA + "-" + i;
                esiti.add(pool.submit(() -> {
                    pronti.countDown();
                    via.await();
                    return conferma(token, password).getResponse().getStatus();
                }));
            }
            assertThat(pronti.await(10, TimeUnit.SECONDS)).isTrue();
            via.countDown();

            List<Integer> riusciti = new ArrayList<>();
            for (int i = 0; i < tentativi; i++) {
                int stato = esiti.get(i).get(2, TimeUnit.MINUTES);
                if (stato == 200) {
                    riusciti.add(i);
                } else {
                    assertThat(stato).as("tentativo " + i).isEqualTo(410);
                }
            }
            assertThat(riusciti.size()).as("conferme riuscite: " + riusciti).isEqualTo(1);
            String hash = hashDi(account);
            for (int i = 0; i < tentativi; i++) {
                assertThat(encoder.matches(PASSWORD_NUOVA + "-" + i, hash)).as("password " + i).isEqualTo(riusciti.contains(i));
            }
            assertThat(linkAperti(account)).isEqualTo(0);
        } finally {
            pool.shutdownNow();
        }
    }

    // richiesta del link: forma, limite e CSRF

    @Test
    @DisplayName("Email malformata, di tipo sbagliato o assente: 400 sul campo e nessun invio")
    void richiestaConEmailNonValida() throws Exception {
        for (String corpo : List.of("{\"email\":\"non-una-email\"}", "{\"email\":12345}", "{\"email\":true}",
                "{\"email\":[\"a@picus.test\"]}", "{}")) {
            MvcResult esito = mvc.perform(post("/api/auth/recupera").with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(corpo)).andReturn();
            assertThat(esito.getResponse().getStatus()).as(corpo).isEqualTo(400);
            String risposta = esito.getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(JsonPath.<Object>read(risposta, "$.campi.email")).as(corpo).isEqualTo(EmailDigitata.MESSAGGIO_NON_VALIDA);
        }
        attendiElaborazioni();
        assertThat(posta.recuperiConsegnatiTranneSentinelle()).isEqualTo(List.of());
    }

    @Test
    @DisplayName("Quarta richiesta in 5 minuti per lo stesso indirizzo: 429, anche se l'indirizzo non esiste")
    void limiteDiRichiestePerIndirizzo() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        String sconosciuta = "sconosciuta-" + UUID.randomUUID() + "@picus.test";
        // Soglia proposta in regole-accessi.md (3 richieste ogni 5 minuti), ancora da validare con il PO.
        for (String indirizzo : List.of(account.email(), sconosciuta)) {
            for (int i = 0; i < 3; i++) {
                assertThat(richiediRecupero(indirizzo).getResponse().getStatus())
                        .as(indirizzo + " richiesta " + (i + 1))
                        .isEqualTo(200);
            }
            MvcResult quarta = richiediRecupero(indirizzo);
            assertThat(quarta.getResponse().getStatus()).as(indirizzo).isEqualTo(429);
            assertThat(messaggio(quarta)).isEqualTo(RecuperoPasswordController.MESSAGGIO_TROPPE_RICHIESTE);
        }
        attendiElaborazioni();
        assertThat(posta.recuperiConsegnati(account.email()).size()).isEqualTo(3);

        orologio.imposta(T0.plus(Duration.ofMinutes(5)).plus(UN_MS));
        assertThat(richiediRecupero(account.email()).getResponse().getStatus()).isEqualTo(200);
        attendiElaborazioni();
        assertThat(posta.recuperiConsegnati(account.email()).size()).isEqualTo(4);
    }

    @Test
    @DisplayName("Senza token CSRF richiesta e conferma sono rifiutate con 401 e non cambiano nulla")
    void senzaCsrf() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        String token = richiediLinkValido(account);
        String hashPrima = hashDi(account);

        assertThat(mvc.perform(post("/api/auth/recupera").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + account.email() + "\"}")).andReturn().getResponse().getStatus())
                .isEqualTo(401);
        assertThat(mvc.perform(post("/api/auth/recupera/conferma").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\",\"nuovaPassword\":\"" + PASSWORD_NUOVA + "\"}"))
                .andReturn().getResponse().getStatus())
                .isEqualTo(401);
        attendiElaborazioni();

        assertThat(posta.recuperiConsegnati(account.email()).size()).isEqualTo(1);
        assertThat(hashDi(account)).isEqualTo(hashPrima);
        assertThat(linkValido(token)).isTrue();
    }

    // pagina /recupera: elementi del documento renderizzato che recupero.js usa

    /*
    I test JavaScript (src/test/js/recupero.test.mjs) verificano il comportamento dello script su un DOM finto. Qui si
    verifica l'altra metà del collegamento, sul documento che il server invia davvero, letto con il parser HTML che
    Thymeleaf usa per i template (AttoParser): i commenti restano fuori dagli elementi e gli attributi valgono con
    qualunque tipo di apici. La pagina è la stessa con e senza link, perché il token sta nel frammento e il server non
    lo riceve: deve caricare lo script come modulo e i form devono esporre gli endpoint, gli elementi e i campi che lo
    script usa; verifica e invio partono dagli endpoint e dai campi letti dal documento.
    */

    private static final String SCRIPT_RECUPERO = "/js/recupero.js";
    /** Modulo d'ingresso della pagina: importa recupero.js e lo avvia. */
    private static final String INGRESSO_RECUPERO = "/js/pagina-recupero.js";
    /** Elementi che recupero.js cerca per id nella pagina. */
    private static final List<String> ID_PAGINA =
            List.of("titolo-recupero", "descrizione-richiesta", "link-non-valido", "troppi-tentativi", "esito",
                    "riprova-verifica", "pulsante-riprova-verifica");
    /** Elementi che recupero.js cerca per id nel modulo di cambio password. */
    private static final List<String> ID_MODULO_CAMBIO =
            List.of("errore-password", "robustezza", "verifica-password", "nuova-richiesta");
    private static final String AVVISO_LINK_NON_VALIDO =
            "Il link di recupero non è valido, è scaduto oppure è già stato utilizzato.";

    @Test
    @DisplayName("pagina-recupero.js e recupero.js sono serviti come JavaScript, come richiede il browser per un modulo")
    void scriptServitoComeJavaScript() throws Exception {
        for (String script : List.of(INGRESSO_RECUPERO, SCRIPT_RECUPERO)) {
            MvcResult esito = mvc.perform(get(script)).andReturn();

            assertThat(esito.getResponse().getStatus()).as(script).isEqualTo(200);
            String tipo = esito.getResponse().getContentType();
            assertThat(tipo).as(script).isNotNull();
            assertThat(tipo).as(tipo).contains("javascript");
        }
    }

    @Test
    @DisplayName("Pagina: carica lo script, mostra la richiesta del link e nasconde avvisi e cambio password")
    void paginaDiRichiesta() throws Exception {
        Account account = nuovoAccount("OPERATORE", "ATTIVO");

        Document pagina = documento(htmlRecupero());

        assertCaricaLoScript(pagina);
        assertContiene(pagina, "la pagina", ID_PAGINA);
        assertThat(testo(pagina)).contains("Il link vale 15 minuti.");
        for (String nascosto : List.of("link-non-valido", "troppi-tentativi", "riprova-verifica")) {
            assertThat(conId(pagina, nascosto).get(0).hasAttribute("hidden")).as("#" + nascosto + " visibile").isTrue();
        }
        assertThat(modulo(pagina, "cambio-password").hasAttribute("hidden")).as("cambio password visibile senza link").isTrue();
        Element modulo = modulo(pagina, "richiesta-recupero");
        assertThat(modulo.hasAttribute("hidden")).isFalse();
        assertPulsanteDiInvio(modulo);
        assertThat(nomiDeiCampi(modulo)).isEqualTo(List.of("email"));

        // Invio come fa lo script: endpoint e nome del campo letti dal documento
        MvcResult invio = mvc.perform(post(endpoint(modulo)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"" + nomiDeiCampi(modulo).get(0) + "\":\"" + account.email() + "\"}"))
                .andReturn();
        assertThat(invio.getResponse().getStatus()).isEqualTo(200);
        attendiElaborazioni();
        assertThat(posta.recuperiConsegnati(account.email()).size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Link valido: la verifica apre il modulo, che cambia la password senza token nel documento")
    void paginaConLinkValido() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        String token = richiediLinkValido(account);

        String html = htmlRecupero();
        Document pagina = documento(html);

        assertCaricaLoScript(pagina);
        assertThat(html).as("il token non passa dal server con la pagina").doesNotContain(token);
        assertThat(testo(pagina)).contains("almeno 12 caratteri");
        Element modulo = modulo(pagina, "cambio-password");
        assertContiene(modulo, "il modulo #cambio-password", ID_MODULO_CAMBIO);
        assertThat(elementi(modulo, "fieldset").size()).as("lo script disattiva il fieldset del modulo").isEqualTo(1);
        assertPulsanteDiInvio(modulo);
        assertThat(Set.copyOf(nomiDeiCampi(modulo))).isEqualTo(Set.of("nuovaPassword", "confermaPassword"));
        for (String nome : List.of("nuovaPassword", "confermaPassword")) {
            assertThat(campo(modulo, nome).getAttributeValue("type")).isEqualTo("password");
            assertThat(campo(modulo, nome).getAttributeValue("autocomplete")).isEqualTo("new-password");
        }

        // Verifica come fa lo script: endpoint letto dal documento, token letto dal frammento
        MvcResult verifica = verificaLink(endpointVerifica(modulo), token);
        assertThat(verifica.getResponse().getStatus()).isEqualTo(200);
        assertThat(verifica.getResponse().getContentAsString(StandardCharsets.UTF_8)).isEqualTo("{\"valido\":true}");

        // Invio come fa lo script: endpoint letto dal documento, token tenuto in memoria
        MvcResult invio = mvc.perform(post(endpoint(modulo)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\",\"nuovaPassword\":\"" + PASSWORD_NUOVA + "\"}"))
                .andReturn();
        assertThat(invio.getResponse().getStatus()).isEqualTo(200);
        var sessione = (MockHttpSession) invio.getRequest().getSession(false);
        assertThat(sessione).isNotNull();
        String htmlLogin = mvc.perform(get("/login").session(sessione))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(testo(documento(htmlLogin))).contains(RecuperoPasswordController.MESSAGGIO_PASSWORD_CAMBIATA);
        String htmlRicaricato = mvc.perform(get("/login").session(sessione))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(testo(documento(htmlRicaricato))).doesNotContain(RecuperoPasswordController.MESSAGGIO_PASSWORD_CAMBIATA);
        assertThat(statoLogin(account.email(), PASSWORD_NUOVA)).isEqualTo(204);
    }

    @Test
    @DisplayName("Link usato: la verifica risponde solo non valido, la pagina ha l'avviso e la richiesta di un nuovo link")
    void paginaConLinkUsato() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        String token = richiediLinkValido(account);
        assertThat(conferma(token, PASSWORD_NUOVA).getResponse().getStatus()).isEqualTo(200);

        Document pagina = documento(htmlRecupero());

        MvcResult verifica = verificaLink(endpointVerifica(modulo(pagina, "cambio-password")), token);
        assertThat(verifica.getResponse().getStatus()).isEqualTo(200);
        assertThat(verifica.getResponse().getContentAsString(StandardCharsets.UTF_8)).isEqualTo("{\"valido\":false}");
        assertCaricaLoScript(pagina);
        assertThat(testo(conId(pagina, "link-non-valido").get(0))).contains(AVVISO_LINK_NON_VALIDO);
        assertThat(endpoint(modulo(pagina, "richiesta-recupero"))).isEqualTo("/api/auth/recupera");
    }

    // helper

    private Account nuovoAccount(String ruolo, String stato) {
        UUID id = UUID.randomUUID();
        String email = "rec-" + id + "@picus.test";
        String nome = "Utente di prova " + ruolo;
        // Come dopo la registrazione: chi è in attesa di attivazione non ha ancora scelto una password
        String hash = "IN_ATTESA_DI_ATTIVAZIONE".equals(stato) ? null : BCRYPT_VELOCE.encode(PASSWORD_VECCHIA);
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, ?, ?)
                """, id, email, hash, nome, ruolo, stato);
        if ("OPT".equals(ruolo)) {
            String codiceStruttura = "R-" + id.toString().replace("-", "").substring(0, 26);
            jdbc.update("""
                    insert into utenze_profili_opt (account_id, codice_struttura, comune_codice)
                    values (?, ?, 'napoli')
                    """, id, codiceStruttura);
        }
        return new Account(id, email, nome);
    }

    private MvcResult richiediRecupero(String email) throws Exception {
        return mvc.perform(post("/api/auth/recupera").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andReturn();
    }

    /** Chiede il link per un account attivo e restituisce il token dell'ultima email ricevuta. */
    private String richiediLinkValido(Account account) throws Exception {
        assertThat(richiediRecupero(account.email()).getResponse().getStatus()).isEqualTo(200);
        attendiElaborazioni();
        List<PostaDiProva.Email> ricevute = posta.recuperiConsegnati(account.email());
        assertThat(ricevute).as("nessuna email per " + account.email()).isNotEmpty();
        return ricevute.get(ricevute.size() - 1).token();
    }

    /**
     * Aspetta che siano finite tutte le richieste di recupero accodate finora: con un solo thread la sentinella è
     * elaborata dopo di loro.
     */
    private void attendiElaborazioni() throws InterruptedException {
        Account sentinella = nuovoAccount("BANCO", "ATTIVO");
        posta.segnaSentinella(sentinella.email());
        assertThat(richiestaRecupero.richiedi(sentinella.email())).as("coda del recupero piena").isTrue();
        posta.attendiRecuperi(sentinella.email(), 1, Duration.ofSeconds(20));
    }

    private MvcResult conferma(String token, String nuovaPassword) throws Exception {
        return mvc.perform(post("/api/auth/recupera/conferma").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\",\"nuovaPassword\":\"" + nuovaPassword + "\"}"))
                .andReturn();
    }

    private MvcResult verificaLink(String endpoint, String token) throws Exception {
        return mvc.perform(post(endpoint).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"))
                .andReturn();
    }

    /** Verifica del link come la fa recupero.js: vero se il link apre la scelta della nuova password. */
    private boolean linkValido(String token) throws Exception {
        MvcResult esito = verificaLink("/api/auth/recupera/verifica", token);
        assertThat(esito.getResponse().getStatus()).isEqualTo(200);
        return JsonPath.read(esito.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.valido");
    }

    private String htmlRecupero() throws Exception {
        MvcResult esito = mvc.perform(get("/recupera").accept(MediaType.TEXT_HTML)).andReturn();
        assertThat(esito.getResponse().getStatus()).isEqualTo(200);
        return esito.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private MockHttpSession sessioneDi(String email, String password) throws Exception {
        MvcResult accesso = mvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andReturn();
        assertThat(accesso.getResponse().getStatus()).isEqualTo(204);
        return (MockHttpSession) accesso.getRequest().getSession(false);
    }

    private int statoAvvisi(MockHttpSession sessione) throws Exception {
        return mvc.perform(get("/api/avvisi").session(sessione)).andReturn().getResponse().getStatus();
    }

    private int statoLogin(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andReturn().getResponse().getStatus();
    }

    private static String messaggio(MvcResult esito) throws Exception {
        return JsonPath.read(esito.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.messaggio");
    }

    private String hashDi(Account account) {
        return jdbc.queryForObject("select password_hash from utenze_account where id = ?", String.class, account.id());
    }

    private int linkDi(Account account) {
        return jdbc.queryForObject("select count(*) from utenze_token_recupero_password where account_id = ?",
                Integer.class, account.id());
    }

    private int linkAperti(Account account) {
        return jdbc.queryForObject("select count(*) from utenze_token_recupero_password where account_id = ? and usato_il is null",
                Integer.class, account.id());
    }

    /** Documento HTML letto con il parser dei template Thymeleaf. */
    private static Document documento(String html) throws ParseException {
        return new DOMMarkupParser(ParseConfiguration.htmlConfiguration()).parse("recupero", html);
    }

    /** Il nodo, se è un elemento, e tutti gli elementi che contiene, in ordine: commenti e testo esclusi. */
    private static List<Element> elementi(INestableNode radice) {
        List<Element> trovati = new ArrayList<>();
        if (radice instanceof Element elemento) {
            trovati.add(elemento);
        }
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof INestableNode annidato) {
                trovati.addAll(elementi(annidato));
            }
        }
        return trovati;
    }

    private static List<Element> elementi(INestableNode radice, String nome) {
        return elementi(radice).stream().filter(e -> e.elementNameMatches(nome)).toList();
    }

    private static List<Element> conId(INestableNode radice, String id) {
        return elementi(radice).stream().filter(e -> id.equals(e.getAttributeValue("id"))).toList();
    }

    /** Testo visibile del documento: i commenti non contano. */
    private static String testo(INestableNode radice) {
        StringBuilder testo = new StringBuilder();
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof Text parte) {
                testo.append(parte.getContent()).append(' ');
            } else if (figlio instanceof INestableNode annidato) {
                testo.append(testo(annidato)).append(' ');
            }
        }
        return testo.toString().replaceAll("\\s+", " ");
    }

    private static void assertCaricaLoScript(Document pagina) {
        List<Element> script = elementi(pagina, "script").stream()
                // I moduli hanno la versione nel percorso: /js/{versione}/pagina-recupero.js.
                .filter(e -> INGRESSO_RECUPERO.equals(String.valueOf(e.getAttributeValue("src")).replaceFirst("^/js/[0-9a-f]{10}/", "/js/")))
                .toList();
        assertThat(script.size()).as("la pagina deve caricare " + INGRESSO_RECUPERO + " una volta").isEqualTo(1);
        assertThat(script.get(0).getAttributeValue("type"))
                .as("pagina-recupero.js usa import: va caricato come modulo")
                .isEqualTo("module");
    }

    private static Element modulo(Document pagina, String id) {
        List<Element> trovati = conId(pagina, id);
        assertThat(trovati.size()).as("modulo #" + id).isEqualTo(1);
        assertThat(trovati.get(0).elementNameMatches("form")).as("#" + id + " non è un form").isTrue();
        return trovati.get(0);
    }

    private static void assertContiene(INestableNode radice, String dove, List<String> id) {
        for (String atteso : id) {
            assertThat(conId(radice, atteso).size()).as("#" + atteso + " in " + dove).isEqualTo(1);
        }
    }

    private static void assertPulsanteDiInvio(Element modulo) {
        assertThat(elementi(modulo, "button"))
                .as("pulsante di invio assente nel modulo #" + modulo.getAttributeValue("id"))
                .anyMatch(b -> "submit".equals(b.getAttributeValue("type")));
    }

    private static String endpoint(Element modulo) {
        String endpoint = modulo.getAttributeValue("data-endpoint");
        assertThat(endpoint).as("data-endpoint assente nel modulo #" + modulo.getAttributeValue("id")).isNotNull();
        return endpoint;
    }

    private static String endpointVerifica(Element modulo) {
        String endpoint = modulo.getAttributeValue("data-endpoint-verifica");
        assertThat(endpoint).as("data-endpoint-verifica assente nel modulo #" + modulo.getAttributeValue("id")).isNotNull();
        return endpoint;
    }

    /** Nomi dei campi del modulo, inclusi quelli usati solo per la verifica nel browser. */
    private static List<String> nomiDeiCampi(Element modulo) {
        return elementi(modulo, "input").stream().map(e -> e.getAttributeValue("name")).toList();
    }

    private static Element campo(Element modulo, String nome) {
        List<Element> trovati = elementi(modulo, "input").stream()
                .filter(e -> nome.equals(e.getAttributeValue("name")))
                .toList();
        assertThat(trovati.size()).as("campo " + nome).isEqualTo(1);
        return trovati.get(0);
    }

    private static String sha256(String testo) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(testo.getBytes(StandardCharsets.UTF_8)));
    }

    // sostituti del contesto

    @TestConfiguration(proxyBeanMethods = false)
    static class OrologioDiProva {

        /** Prevale sull'orologio di {@code ConfigurazioneTempo}. */
        @Bean
        @Primary
        OrologioFinto orologioFinto() {
            return new OrologioFinto(T0);
        }
    }

    /** Fake manuale dell'orologio: l'istante cambia solo quando il test lo decide. */
    static final class OrologioFinto extends Clock {
        private volatile Instant istante;

        OrologioFinto(Instant iniziale) {
            this.istante = iniziale;
        }

        void imposta(Instant nuovo) {
            this.istante = nuovo;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }

        @Override
        public Instant instant() {
            return istante;
        }
    }
}
