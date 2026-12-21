package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import it.unina.picus.shared.IntegrazionePostgresql;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.jayway.jsonpath.JsonPath;

/*
Backend del login (#25) e casi di sicurezza collegati, con la catena di Spring Security reale e
PostgreSQL reale. Gli account sono righe di {@code utenze_account} con hash BCrypt, quindi il
percorso è lo stesso della produzione: filtro JSON, {@code AutenticazionePicus},
{@code UtenzeService}, {@code VerificaSessioneFilter}, CSRF e permessi di ruolo.
Ogni test usa email uniche e azzera il limitatore, così i test non dipendono dall'ordine.

Le soglie del blocco sono quelle fissate dalla #25 (cinque fallimenti), scritte qui come valori e non
lette dal codice di produzione: se il limite cambiasse, questi test devono fallire.

L'accesso alle aree dei ruoli (200 per il proprio ruolo, 403 per gli altri) si verifica sulle
dashboard reali servite da AreaController (#108).
*/
@DisplayName("Login, sessione, revoca e CSRF su PostgreSQL (#25)")
@IntegrazionePostgresql
class AccessoLoginPostgresTest {

    private static final String PASSWORD = "Password-di-prova-1";
    private static final String ERRORE_GENERICO = "{\"errore\":\"Credenziali non valide\"}";
    private static final String ERRORE_BLOCCO =
            "{\"errore\":\"Accesso temporaneamente bloccato. Riprova tra poco.\"}";
    /** Dashboard reali dei tre ruoli. */
    private static final Map<String, String> AREE = Map.of(
            "BANCO", "/banco/dashboard", "OPT", "/opt/dashboard", "OPERATORE", "/operatore/dashboard");

    /** Fallimenti ammessi prima del blocco, fissati dalla #25 (AC3). */
    private static final int FALLIMENTI_AMMESSI = 5;

    /** Una richiesta che una OPT con profilo può davvero salvare (201): misura e comune del catalogo iniziale. */
    private static final String RICHIESTA_VALIDA =
            "{\"misuraId\":1,\"tipoDestinatario\":\"PERSONA\",\"comuneCodice\":\"napoli\"}";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private LimitatoreAccessi limitatore;

    private String hash;

    private record Account(UUID id, String email) { }

    @BeforeEach
    void prepara() {
        limitatore.azzeraTutto();
        hash = encoder.encode(PASSWORD);
    }

    //infrastruttura

    @Test
    @DisplayName("La suite gira su PostgreSQL con tutte le migrazioni Flyway riuscite")
    void databaseDellaSuiteEPostgres() throws Exception {
        try (Connection connessione = dataSource.getConnection()) {
            assertThat(connessione.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
        }
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where not success", Integer.class))
                .isEqualTo(0);
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success", Integer.class))
                .isGreaterThan(0);
    }

    //login per ruolo e aree

    @ParameterizedTest(name = "{0}: login, reindirizzamento alla propria dashboard e area aperta")
    @CsvSource({"BANCO,/banco/dashboard", "OPT,/opt/dashboard", "OPERATORE,/operatore/dashboard"})
    void loginApreLAreaDelProprioRuolo(String ruolo, String dashboard) throws Exception {
        Account account = nuovoAccount(ruolo, "ATTIVO");

        MvcResult esito = accedi(account.email(), PASSWORD, null);

        assertThat(esito.getResponse().getStatus()).isEqualTo(204);
        MockHttpSession sessione = sessione(esito);
        assertThat(autenticata(sessione)).isTrue();
        // Redirect esatto alla dashboard reale del ruolo.
        mvc.perform(get("/").session(sessione))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(dashboard));
        // La sessione apre davvero la dashboard del ruolo.
        mvc.perform(get(dashboard).session(sessione))
                .andExpect(status().isOk());
    }

    @ParameterizedTest(name = "{0}: la propria area risponde 200, quelle degli altri ruoli 403")
    @ValueSource(strings = {"BANCO", "OPT", "OPERATORE"})
    void areeRiservateAgliAltriRuoli(String ruolo) throws Exception {
        MockHttpSession sessione = accedi(nuovoAccount(ruolo, "ATTIVO"));

        for (Map.Entry<String, String> area : AREE.entrySet()) {
            if (area.getKey().equals(ruolo)) {
                mvc.perform(get(area.getValue()).session(sessione))
                        .andExpect(status().isOk());
            } else {
                mvc.perform(get(area.getValue()).session(sessione))
                        .andExpect(status().isForbidden());
                mvc.perform(get(area.getValue()).session(sessione).accept(MediaType.APPLICATION_JSON))
                        .andExpect(status().isForbidden())
                        .andExpect(content().string(""));
            }
        }
    }

    @ParameterizedTest(name = "{0}: /api/richieste/mie={1}, /api/richieste/coda={2}")
    @CsvSource({"BANCO,403,200", "OPT,200,403", "OPERATORE,403,403"})
    void apiDellaCodaERiservataPerRuolo(String ruolo, int mie, int coda) throws Exception {
        MockHttpSession sessione = accedi(nuovoAccount(ruolo, "ATTIVO"));

        assertThat(statoDi(get("/api/richieste/mie"), sessione)).isEqualTo(mie);
        assertThat(statoDi(get("/api/richieste/coda"), sessione)).isEqualTo(coda);
    }

    //credenziali errate e revoca

    @Test
    @DisplayName("Credenziali errate e account non attivi: stesso esito pubblico e nessuna sessione autenticata")
    void stessoEsitoPubblicoPerCredenzialiErrateERevocati() throws Exception {
        Account attivo = nuovoAccount("OPT", "ATTIVO");
        Account revocato = nuovoAccount("OPT", "REVOCATO");
        Account inAttesa = nuovoAccount("OPT", "IN_ATTESA_DI_ATTIVAZIONE");

        Map<String, MvcResult> casi = new LinkedHashMap<>();
        casi.put("email sconosciuta", accedi("sconosciuta-" + UUID.randomUUID() + "@picus.test", PASSWORD, null));
        casi.put("password errata", accedi(attivo.email(), "sbagliata", null));
        casi.put("password vuota", accedi(attivo.email(), "", null));
        casi.put("account revocato", accedi(revocato.email(), PASSWORD, null));
        casi.put("account in attesa di attivazione", accedi(inAttesa.email(), PASSWORD, null));

        for (Map.Entry<String, MvcResult> caso : casi.entrySet()) {
            MvcResult esito = caso.getValue();
            assertThat(esito.getResponse().getStatus()).as(caso.getKey()).isEqualTo(401);
            assertThat(esito.getResponse().getContentAsString()).as(caso.getKey()).isEqualTo(ERRORE_GENERICO);
            MockHttpSession sessione = (MockHttpSession) esito.getRequest().getSession(false);
            assertThat(autenticata(sessione)).as("sessione autenticata dopo: " + caso.getKey()).isFalse();
            assertThat(statoDi(get("/api/richieste/mie"), sessione)).as(caso.getKey()).isEqualTo(401);
        }
    }

    //blocco temporaneo

    @Test
    @DisplayName("Dopo cinque tentativi falliti il sesto è bloccato con 429, anche con la password giusta")
    void bloccoTemporaneoDopoCinqueFallimenti() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        for (int i = 0; i < FALLIMENTI_AMMESSI; i++) {
            assertThat(accedi(account.email(), "sbagliata", null).getResponse().getStatus()).isEqualTo(401);
        }

        // Stessa email scritta in maiuscolo: la chiave del limitatore è normalizzata.
        MvcResult bloccato = accedi(account.email().toUpperCase(Locale.ROOT), PASSWORD, null);

        assertThat(bloccato.getResponse().getStatus()).isEqualTo(429);
        assertThat(bloccato.getResponse().getContentAsString()).isEqualTo(ERRORE_BLOCCO);
        assertThat(autenticata((MockHttpSession) bloccato.getRequest().getSession(false))).isFalse();

        // Il blocco riguarda solo quell'email.
        assertThat(accedi(nuovoAccount("OPT", "ATTIVO").email(), PASSWORD, null).getResponse().getStatus()).isEqualTo(204);
    }

    @Test
    @DisplayName("Un accesso riuscito azzera i tentativi falliti")
    void accessoRiuscitoAzzeraIlContatore() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        for (int i = 0; i < FALLIMENTI_AMMESSI - 1; i++) {
            assertThat(accedi(account.email(), "sbagliata", null).getResponse().getStatus()).isEqualTo(401);
        }
        assertThat(accedi(account.email(), PASSWORD, null).getResponse().getStatus()).isEqualTo(204);

        for (int i = 0; i < FALLIMENTI_AMMESSI; i++) {
            assertThat(accedi(account.email(), "sbagliata", null).getResponse().getStatus())
                    .as("tentativo " + (i + 1) + " dopo l'azzeramento")
                    .isEqualTo(401);
        }
        assertThat(accedi(account.email(), "sbagliata", null).getResponse().getStatus()).isEqualTo(429);
    }

    @Test
    @DisplayName("Venti tentativi concorrenti sulla stessa email: cinque verificati (401), quindici bloccati (429)")
    void tentativiConcorrenti() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        int tentativi = 20;
        ExecutorService pool = Executors.newFixedThreadPool(tentativi);
        try {
            CountDownLatch pronti = new CountDownLatch(tentativi);
            CountDownLatch via = new CountDownLatch(1);
            List<Future<Integer>> esiti = new ArrayList<>();
            for (int i = 0; i < tentativi; i++) {
                esiti.add(pool.submit(() -> {
                    pronti.countDown();
                    via.await();
                    return accedi(account.email(), "sbagliata", null).getResponse().getStatus();
                }));
            }
            assertThat(pronti.await(10, TimeUnit.SECONDS)).isTrue();
            via.countDown();

            int nonAutorizzati = 0;
            int bloccati = 0;
            for (Future<Integer> esito : esiti) {
                int stato = esito.get(2, TimeUnit.MINUTES);
                if (stato == 401) {
                    nonAutorizzati++;
                } else if (stato == 429) {
                    bloccati++;
                } else {
                    throw new AssertionError("Esito inatteso: " + stato);
                }
            }
            assertThat(nonAutorizzati).isEqualTo(FALLIMENTI_AMMESSI);
            assertThat(bloccati).isEqualTo(tentativi - FALLIMENTI_AMMESSI);
        } finally {
            pool.shutdownNow();
        }
    }

    //sessione e logout

    @Test
    @DisplayName("Il login ruota l'identificativo della sessione preesistente")
    void loginRuotaLaSessione() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        MockHttpSession preesistente = new MockHttpSession();
        String idPrima = preesistente.getId();
        // Come un browser che rimanda il cookie della sessione anonima: la strategia di Spring Security
        // ruota l'ID solo se la richiesta ne dichiara uno valido.
        assertThat(mvc.perform(get("/api/richieste/mie").session(preesistente).with(idSessioneInviato(idPrima)))
                .andReturn().getResponse().getStatus())
                .isEqualTo(401);

        MvcResult esito = accedi(account.email(), PASSWORD, preesistente);

        assertThat(esito.getResponse().getStatus()).isEqualTo(204);
        MockHttpSession dopo = sessione(esito);
        assertThat(dopo).isNotNull();
        assertThat(dopo.getId()).isNotEqualTo(idPrima);
        assertThat(autenticata(dopo)).isTrue();
        assertThat(statoDi(get("/api/richieste/mie"), dopo)).isEqualTo(200);
    }

    @Test
    @DisplayName("Il logout termina la sessione e le richieste successive sono negate")
    void logoutTerminaLaSessione() throws Exception {
        MockHttpSession sessione = accedi(nuovoAccount("OPT", "ATTIVO"));
        assertThat(statoDi(get("/api/richieste/mie"), sessione)).isEqualTo(200);

        mvc.perform(post("/api/auth/logout").with(csrf()).session(sessione))
                .andExpect(status().isNoContent());

        assertThat(sessione.isInvalid()).isTrue();
        assertThat(statoDi(get("/api/richieste/mie"), sessione)).isEqualTo(401);
    }

    //revoca con sessione aperta

    @Test
    @DisplayName("Revoca: la richiesta successiva riceve 401 senza dati, la sessione si chiude e il nuovo login è negato")
    void revocaChiudeLaSessioneSuApi() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        MockHttpSession sessione = accedi(account);
        assertThat(statoDi(get("/api/richieste/mie"), sessione)).isEqualTo(200);

        revoca(account);

        mvc.perform(get("/api/richieste/mie").session(sessione))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
        assertThat(sessione.isInvalid()).isTrue();
        assertThat(statoDi(get("/api/richieste/mie"), sessione)).isEqualTo(401);
        assertThat(accedi(account.email(), PASSWORD, null).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("Revoca: una pagina HTML rimanda a /login?sessione e chiude la sessione")
    void revocaChiudeLaSessioneSuPaginaHtml() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        MockHttpSession sessione = accedi(account);
        revoca(account);

        mvc.perform(get("/opt/dashboard").session(sessione))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?sessione"));
        assertThat(sessione.isInvalid()).isTrue();
    }

    @Test
    @DisplayName("Revoca: stesso esito qualunque metodo, con o senza token CSRF, e nessuna richiesta salvata")
    void revocaPrimaDiCsrfEPermessi() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        MockHttpSession conToken = accedi(account);
        MockHttpSession senzaToken = accedi(account);
        revoca(account);

        mvc.perform(post("/api/richieste").with(csrf()).session(conToken)
                        .contentType(MediaType.APPLICATION_JSON).content(RICHIESTA_VALIDA))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/richieste").session(senzaToken)
                        .contentType(MediaType.APPLICATION_JSON).content(RICHIESTA_VALIDA))
                .andExpect(status().isUnauthorized());
        assertThat(richiesteDi(account)).isEqualTo(0);
    }

    @Test
    @DisplayName("Revoca: l'esito non dipende dall'area, nemmeno se il ruolo non basterebbe")
    void revocaPrimaDeiPermessiDiRuolo() throws Exception {
        Account account = nuovoAccount("OPERATORE", "ATTIVO");
        MockHttpSession sessione = accedi(account);
        revoca(account);

        mvc.perform(get("/banco/dashboard").session(sessione))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?sessione"));
    }

    //CSRF

    @Test
    @DisplayName("Con sessione valida, un POST senza token CSRF riceve 403 e non salva nulla; con il token la stessa richiesta è salvata")
    void postSenzaTokenConSessioneValida() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        MockHttpSession sessione = accedi(account);

        mvc.perform(post("/api/richieste").session(sessione)
                        .contentType(MediaType.APPLICATION_JSON).content(RICHIESTA_VALIDA))
                .andExpect(status().isForbidden());
        assertThat(richiesteDi(account)).isEqualTo(0);

        mvc.perform(post("/api/auth/logout").session(sessione)).andExpect(status().isForbidden());
        assertThat(sessione.isInvalid()).isFalse();
        assertThat(statoDi(get("/api/richieste/mie"), sessione)).isEqualTo(200);

        // Controllo positivo: stesso account, stesso corpo, token valido.
        mvc.perform(post("/api/richieste").with(csrf()).session(sessione)
                        .contentType(MediaType.APPLICATION_JSON).content(RICHIESTA_VALIDA))
                .andExpect(status().isCreated());
        assertThat(richiesteDi(account)).isEqualTo(1);
    }

    @Test
    @DisplayName("Senza sessione e senza token CSRF: 401 per le API, 403 per le pagine HTML")
    void postSenzaSessioneESenzaToken() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"a@picus.test\",\"password\":\"x\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/richieste").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/login").accept(MediaType.TEXT_HTML)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .content("username=a%40picus.test&password=x"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Il token ottenuto da /api/auth/csrf è accettato nella stessa sessione, uno falso no")
    void tokenDelServerEAccettato() throws Exception {
        Account account = nuovoAccount("OPT", "ATTIVO");
        MockHttpSession sessione = new MockHttpSession();
        String corpo = mvc.perform(get("/api/auth/csrf").session(sessione))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(corpo, "$.token");
        String intestazione = JsonPath.read(corpo, "$.headerName");

        mvc.perform(post("/api/auth/login").session(sessione).header(intestazione, "token-falso")
                        .contentType(MediaType.APPLICATION_JSON).content(credenziali(account.email(), PASSWORD)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").session(sessione).header(intestazione, token)
                        .contentType(MediaType.APPLICATION_JSON).content(credenziali(account.email(), PASSWORD)))
                .andExpect(status().isNoContent());
    }

    //helper

    /**
     * Account di prova; per una OPT crea anche il profilo, necessario per salvare richieste, con un
     * codice fiscale sintetico come una OPT registrata dopo la V17 (#44).
     */
    private Account nuovoAccount(String ruolo, String stato) {
        UUID id = UUID.randomUUID();
        String email = "t-" + id + "@picus.test";
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, ?, ?)
                """, id, email, hash, "Account di prova", ruolo, stato);
        if ("OPT".equals(ruolo)) {
            String codiceStruttura = "T-" + id.toString().replace("-", "").substring(0, 26);
            jdbc.update("""
                    insert into utenze_profili_opt (account_id, codice_struttura, comune_codice)
                    values (?, ?, 'napoli')
                    """, id, codiceStruttura);
        }
        return new Account(id, email);
    }

    private void revoca(Account account) {
        jdbc.update("update utenze_account set stato = 'REVOCATO' where id = ?", account.id());
    }

    private int richiesteDi(Account account) {
        return jdbc.queryForObject("select count(*) from richieste where titolare_id = ?", Integer.class, account.id());
    }

    /**
     * Login JSON. Con una sessione preesistente la richiesta dichiara anche il suo ID, come farebbe il
     * cookie inviato dal browser: senza, MockMvc installa la sessione ma non l'ID richiesto.
     */
    private MvcResult accedi(String email, String password, MockHttpSession preesistente) throws Exception {
        MockHttpServletRequestBuilder richiesta = post("/api/auth/login").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(credenziali(email, password));
        if (preesistente != null) {
            richiesta.session(preesistente).with(idSessioneInviato(preesistente.getId()));
        }
        return mvc.perform(richiesta).andReturn();
    }

    /** Login con le credenziali valide di un account di prova, con esito 204 atteso. */
    private MockHttpSession accedi(Account account) throws Exception {
        MvcResult esito = accedi(account.email(), PASSWORD, null);
        assertThat(esito.getResponse().getStatus()).isEqualTo(204);
        return sessione(esito);
    }

    /** Imposta l'ID di sessione dichiarato dal client, come il cookie JSESSIONID. */
    private static RequestPostProcessor idSessioneInviato(String id) {
        return richiesta -> {
            richiesta.setRequestedSessionId(id);
            return richiesta;
        };
    }

    private int statoDi(MockHttpServletRequestBuilder richiesta, MockHttpSession sessione) throws Exception {
        if (sessione != null) {
            richiesta.session(sessione);
        }
        return mvc.perform(richiesta).andReturn().getResponse().getStatus();
    }

    private static String credenziali(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    private static MockHttpSession sessione(MvcResult esito) {
        return (MockHttpSession) esito.getRequest().getSession(false);
    }

    private static boolean autenticata(MockHttpSession sessione) {
        return sessione != null && !sessione.isInvalid()
                && sessione.getAttribute(SPRING_SECURITY_CONTEXT_KEY) != null;
    }
}