package it.unina.picus.utenze.web;

import static it.unina.picus.utenze.web.ClientPasskey.PASSWORD;
import static it.unina.picus.utenze.web.ClientPasskey.autenticata;
import static it.unina.picus.utenze.web.ClientPasskey.sessione;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import it.unina.picus.utenze.web.ClientPasskey.Account;

import jakarta.servlet.http.Cookie;

/*
«Resta connesso su questo dispositivo» (#532, #533, #535) con la catena di sicurezza reale e PostgreSQL reale.
Il «dispositivo» del test è il solo cookie PICUS_RESTA_CONNESSO: una richiesta senza la sessione di prima equivale
alla riapertura di PICUS dopo la chiusura completa del browser o dell'app.
Tecniche: classi di equivalenza su ruoli, modi di accesso (modulo, JSON, passkey) e motivi di invalidazione
(uscita, cambio e recupero della password, revoca, scadenza, segreto copiato); valori limite sulla tolleranza della
rotazione; transizioni di stato del dispositivo (emesso, ruotato, dimenticato).
*/
@DisplayName("Resta connesso sul dispositivo personale su PostgreSQL (#532)")
class RestaConnessoPostgresTest extends IntegrazionePostgresBase {

    private static final String COOKIE = RestaConnessoFilter.COOKIE;
    private static final long TRENTA_GIORNI = Duration.ofDays(30).toSeconds();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private LimitatoreAccessi limitatore;
    @Autowired
    private AmministrazioneUtenze amministrazione;
    @Value("${picus.app.base-url}")
    private String origine;

    private ClientPasskey client;

    @BeforeEach
    void prepara() {
        limitatore.azzeraTutto();
        client = new ClientPasskey(mvc, jdbc, encoder.encode(PASSWORD), origine);
    }

    // emissione

    @ParameterizedTest(name = "{0}: con l'opzione il modulo di accesso consegna il cookie del dispositivo")
    @ValueSource(strings = {"BANCO", "OPT", "OPERATORE"})
    void emissioneDalModulo(String ruolo) throws Exception {
        Account account = client.nuovoAccount(ruolo);

        MvcResult esito = dalModulo(account, true);

        assertEquals("/", esito.getResponse().getRedirectedUrl());
        Cookie cookie = cookieDispositivo(esito);
        assertNotNull(cookie, "con l'opzione arriva il cookie del dispositivo");
        assertEquals(TRENTA_GIORNI, cookie.getMaxAge());
        assertTrue(cookie.isHttpOnly());
        assertEquals("/", cookie.getPath());
        String intestazione = intestazioneCookie(esito.getResponse());
        assertTrue(intestazione.contains("SameSite=Lax"), intestazione);
        assertTrue(intestazione.contains("Secure"), intestazione);
        assertEquals(1, dispositivi(account));
        assertFalse(valoreNelDatabase(cookie.getValue()), "il segreto in chiaro non finisce nel database");
    }

    @Test
    @DisplayName("Senza l'opzione, che è spenta per impostazione predefinita, nessun cookie e nessun dispositivo")
    void senzaOpzione() throws Exception {
        Account account = client.nuovoAccount("OPT");

        MvcResult esito = dalModulo(account, false);

        assertEquals("/", esito.getResponse().getRedirectedUrl());
        assertNull(cookieDispositivo(esito));
        assertEquals(0, dispositivi(account));
    }

    @Test
    @DisplayName("Il login JSON accetta restaConnesso e lo ignora se manca o è falso")
    void emissioneDalJson() throws Exception {
        Account account = client.nuovoAccount("OPERATORE");

        assertNull(cookieDispositivo(dalJson(account, "false")));
        assertNull(cookieDispositivo(dalJson(account, null)));
        MvcResult esito = dalJson(account, "true");

        assertEquals(204, esito.getResponse().getStatus());
        assertNotNull(cookieDispositivo(esito));
        assertEquals(1, dispositivi(account));
    }

    @Test
    @DisplayName("Con la passkey l'opzione funziona come con la password")
    void emissioneConPasskey() throws Exception {
        Account account = client.nuovoAccount("OPT");
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(account), dispositivo, "Telefono");

        MockHttpSession anonima = new MockHttpSession();
        assertNull(cookieDispositivo(client.accedi(anonima, dispositivo.firma(client.opzioniAccessoValide(anonima)))));
        anonima = new MockHttpSession();
        MvcResult esito = client.accedi(anonima, conRestaConnesso(dispositivo.firma(client.opzioniAccessoValide(anonima))));

        assertEquals(204, esito.getResponse().getStatus());
        Cookie cookie = cookieDispositivo(esito);
        assertNotNull(cookie);
        assertEquals("/opt/dashboard", riapri(cookie).getResponse().getRedirectedUrl());
    }

    @Test
    @DisplayName("Un nuovo accesso senza l'opzione dimentica il dispositivo connesso in precedenza")
    void nuovoAccessoSenzaOpzione() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie cookie = cookieDispositivo(dalModulo(account, true));

        MvcResult esito = mvc.perform(post("/login").with(csrf()).cookie(cookie)
                .param("username", account.email()).param("password", PASSWORD)).andReturn();

        assertEquals(0, cookieDispositivo(esito).getMaxAge(), "il cookie si cancella");
        assertEquals(0, dispositivi(account));
    }

    // ripristino

    @ParameterizedTest(name = "{0}: riaprendo PICUS si torna nella propria area e il segreto cambia")
    @ValueSource(strings = {"BANCO", "OPT", "OPERATORE"})
    void ripristino(String ruolo) throws Exception {
        Account account = client.nuovoAccount(ruolo);
        Cookie cookie = cookieDispositivo(dalModulo(account, true));
        Instant scadenzaPrima = scadenza(account);

        MvcResult riaperta = riapri(cookie);

        assertEquals("/" + ruolo.toLowerCase() + "/dashboard", riaperta.getResponse().getRedirectedUrl());
        MockHttpSession sessione = sessione(riaperta);
        assertTrue(autenticata(sessione), "il ripristino apre una sessione autenticata");
        Cookie ruotato = cookieDispositivo(riaperta);
        assertNotNull(ruotato);
        assertNotEquals(cookie.getValue(), ruotato.getValue());
        assertEquals(TRENTA_GIORNI, ruotato.getMaxAge(), "30 giorni dall'ultimo utilizzo");
        assertFalse(scadenza(account).isBefore(scadenzaPrima), "la scadenza si sposta in avanti");
        assertEquals(200, mvc.perform(get("/" + ruolo.toLowerCase() + "/dashboard").session(sessione))
                .andReturn().getResponse().getStatus());
        assertEquals(1, dispositivi(account), "la rotazione non crea un secondo dispositivo");
    }

    @Test
    @DisplayName("Senza cookie, riaprendo PICUS si torna alla pagina di accesso")
    void senzaCookie() throws Exception {
        MvcResult esito = mvc.perform(get("/").accept(MediaType.TEXT_HTML)).andReturn();
        assertTrue(esito.getResponse().getRedirectedUrl().endsWith("/login"));
    }

    @Test
    @DisplayName("Una API chiamata dopo la riapertura riceve i dati, non 401")
    void ripristinoDaApi() throws Exception {
        Cookie cookie = cookieDispositivo(dalModulo(client.nuovoAccount("OPT"), true));

        MvcResult esito = mvc.perform(get("/api/notifiche").cookie(cookie).accept(MediaType.APPLICATION_JSON))
                .andReturn();

        assertEquals(200, esito.getResponse().getStatus());
        assertTrue(autenticata(sessione(esito)));
    }

    @Test
    @DisplayName("Una sessione oltre la durata massima si riapre dal dispositivo invece di chiudersi")
    void sessioneScadutaSiRipristina() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MvcResult accesso = dalModulo(account, true);
        Cookie cookie = cookieDispositivo(accesso);
        MockHttpSession vecchia = sessione(accesso);
        mvc.perform(get("/opt/dashboard").session(vecchia)).andReturn();
        vecchia.setAttribute(VerificaSessioneFilter.INIZIO_SESSIONE,
                Instant.now().minus(Duration.ofHours(9)).toEpochMilli());

        MvcResult esito = mvc.perform(get("/opt/dashboard").session(vecchia).cookie(cookie)).andReturn();

        assertEquals(200, esito.getResponse().getStatus());
        assertTrue(vecchia.isInvalid(), "la sessione scaduta si chiude");
        MockHttpSession nuova = sessione(esito);
        assertNotEquals(vecchia.getId(), nuova.getId());
        assertTrue(autenticata(nuova));
    }

    @Test
    @DisplayName("Le schede riaperte insieme: il segreto appena sostituito vale ancora, senza un'altra rotazione")
    void richiesteContemporanee() throws Exception {
        Cookie cookie = cookieDispositivo(dalModulo(client.nuovoAccount("OPT"), true));
        assertNotNull(cookieDispositivo(riapri(cookie)));

        MvcResult seconda = riapri(cookie);

        assertEquals("/opt/dashboard", seconda.getResponse().getRedirectedUrl());
        assertNull(cookieDispositivo(seconda), "il cookie già ruotato dalla prima richiesta resta valido");
    }

    @Test
    @DisplayName("Il flusso degli aggiornamenti e le riletture automatiche non riaprono la sessione")
    void richiesteAutomatiche() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie cookie = cookieDispositivo(dalModulo(account, true));
        String improntaPrima = impronta(account);

        MvcResult flusso = mvc.perform(get("/api/eventi").cookie(cookie)
                .accept(MediaType.TEXT_EVENT_STREAM)).andReturn();
        MvcResult rilettura = mvc.perform(get("/api/notifiche").cookie(cookie)
                .header(VerificaSessioneFilter.LETTURA_AUTOMATICA, "1").accept(MediaType.APPLICATION_JSON)).andReturn();

        assertEquals(401, flusso.getResponse().getStatus());
        assertEquals(401, rilettura.getResponse().getStatus());
        assertEquals(improntaPrima, impronta(account), "il dispositivo non viene usato");
        assertEquals("/opt/dashboard", riapri(cookie).getResponse().getRedirectedUrl(), "e resta valido");
    }

    // invalidazione

    @Test
    @DisplayName("L'uscita dimentica il dispositivo e cancella il cookie")
    void uscita() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MvcResult accesso = dalModulo(account, true);
        Cookie cookie = cookieDispositivo(accesso);

        MvcResult uscita = mvc.perform(post("/logout").with(csrf()).session(sessione(accesso)).cookie(cookie))
                .andReturn();

        assertEquals("/login?logout", uscita.getResponse().getRedirectedUrl());
        assertEquals(0, cookieDispositivo(uscita).getMaxAge());
        assertEquals(0, dispositivi(account));
        assertNonRipristina(cookie);
    }

    @Test
    @DisplayName("L'uscita da un dispositivo lascia connessi gli altri dello stesso account")
    void uscitaDaUnSoloDispositivo() throws Exception {
        Account account = client.nuovoAccount("OPERATORE");
        MvcResult telefono = dalModulo(account, true);
        Cookie computer = cookieDispositivo(dalModulo(account, true));

        mvc.perform(post("/api/auth/logout").with(csrf()).session(sessione(telefono))
                .cookie(cookieDispositivo(telefono))).andReturn();

        assertEquals(1, dispositivi(account));
        assertEquals("/operatore/dashboard", riapri(computer).getResponse().getRedirectedUrl());
    }

    @Test
    @DisplayName("L'uscita chiude anche le altre sessioni aperte dallo stesso dispositivo, non quelle degli altri")
    void uscitaChiudeLeSessioniDelDispositivo() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MvcResult accesso = dalModulo(account, true);
        Cookie telefono = cookieDispositivo(accesso);
        MvcResult accessoComputer = dalModulo(account, true);
        MockHttpSession sessioneComputer = sessione(accessoComputer);
        MvcResult prima = riapri(telefono);
        MvcResult seconda = riapri(telefono);
        MockHttpSession primaScheda = sessione(prima);
        MockHttpSession secondaScheda = sessione(seconda);
        assertNotEquals(primaScheda.getId(), secondaScheda.getId(), "due ripristini concorrenti, due sessioni");

        mvc.perform(post("/logout").with(csrf()).session(primaScheda).cookie(cookieDispositivo(prima))).andReturn();

        for (MockHttpSession chiusa : List.of(secondaScheda, sessione(accesso))) {
            MvcResult pagina = mvc.perform(get("/opt/dashboard").session(chiusa).accept(MediaType.TEXT_HTML))
                    .andReturn();
            assertTrue(pagina.getResponse().getRedirectedUrl().endsWith("/login"), "la sessione del dispositivo è chiusa");
            assertTrue(chiusa.isInvalid());
        }
        MvcResult api = mvc.perform(get("/api/notifiche").session(secondaScheda).accept(MediaType.APPLICATION_JSON))
                .andReturn();
        assertEquals(401, api.getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/opt/dashboard").session(sessioneComputer)).andReturn().getResponse()
                .getStatus(), "l'altro dispositivo resta connesso");
        assertEquals(1, dispositivi(account));
        assertEquals("/opt/dashboard", riapri(cookieDispositivo(accessoComputer)).getResponse().getRedirectedUrl());
    }

    @Test
    @DisplayName("Un cambio della password rende inutilizzabili i dispositivi dell'account")
    void cambioPassword() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie cookie = cookieDispositivo(dalModulo(account, true));

        jdbc.update("update utenze_account set password_hash = ?, versione_credenziali = versione_credenziali + 1 "
                + "where id = ?", encoder.encode("Password-nuova-532"), account.id());

        assertNonRipristina(cookie);
        assertEquals(0, dispositivi(account), "il dispositivo non più valido viene dimenticato");
    }

    @Test
    @DisplayName("La revoca dell'utenza elimina subito tutti i dispositivi dell'account")
    void revoca() throws Exception {
        Account account = client.nuovoAccount("OPERATORE");
        Cookie cookie = cookieDispositivo(dalModulo(account, true));
        cookieDispositivo(dalModulo(account, true));
        assertEquals(2, dispositivi(account));
        Account banco = client.nuovoAccount("BANCO");

        amministrazione.revocaUtenzaOperatore(new IdentitaAutenticata(banco.id(), RuoloUtente.BANCO), account.id());

        assertEquals(0, dispositivi(account));
        assertNonRipristina(cookie);
    }

    @Test
    @DisplayName("Un account non più attivo non si riapre neppure con un dispositivo ancora nel database")
    void accountNonAttivo() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie cookie = cookieDispositivo(dalModulo(account, true));
        client.revocaStato(account);

        assertNonRipristina(cookie);
        assertEquals(0, dispositivi(account));
    }

    @Test
    @DisplayName("Dopo 30 giorni senza utilizzo il dispositivo non riapre la sessione")
    void scadenza() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie cookie = cookieDispositivo(dalModulo(account, true));
        jdbc.update("update utenze_accessi_persistenti set creato_il = now() - interval '31 days', "
                + "scadenza = now() - interval '1 second' where account_id = ?",
                account.id());

        assertNonRipristina(cookie);
        assertEquals(0, dispositivi(account));
    }

    @Test
    @DisplayName("Il segreto sostituito oltre la tolleranza è un cookie copiato: il dispositivo viene dimenticato")
    void segretoCopiato() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie copiato = cookieDispositivo(dalModulo(account, true));
        Cookie legittimo = cookieDispositivo(riapri(copiato));
        jdbc.update("update utenze_accessi_persistenti set ruotato_il = now() - interval '31 seconds' "
                + "where account_id = ?", account.id());

        assertNonRipristina(copiato);
        assertEquals(0, dispositivi(account));
        assertNonRipristina(legittimo);
    }

    @Test
    @DisplayName("Cookie illeggibili o inventati non aprono sessioni e vengono cancellati")
    void cookieNonValidi() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie vero = cookieDispositivo(dalModulo(account, true));
        String id = vero.getValue().substring(0, vero.getValue().indexOf('.'));
        List<String> valori = List.of("x", "senza-punto", UUID.randomUUID() + "." + "A".repeat(43),
                id + "." + "A".repeat(43), id + ".corto", "non-uuid." + "A".repeat(43), id + "." + "!".repeat(43));

        for (String valore : valori) {
            MvcResult esito = riapri(new Cookie(COOKIE, valore));
            assertTrue(esito.getResponse().getRedirectedUrl().endsWith("/login"), valore);
            assertEquals(0, cookieDispositivo(esito).getMaxAge(), valore);
        }
        assertEquals(0, dispositivi(account), "un segreto sbagliato per un dispositivo esistente lo fa dimenticare");
    }

    // operazioni sensibili

    @Test
    @DisplayName("Dopo il ripristino gestire le passkey chiede ancora la password dell'account")
    void passkeyChiedonoLaPassword() throws Exception {
        Cookie cookie = cookieDispositivo(dalModulo(client.nuovoAccount("OPT"), true));
        MockHttpSession ripristinata = sessione(riapri(cookie));

        MvcResult senzaPassword = client.opzioniRegistrazione(ripristinata, "sbagliata", "Telefono");

        assertEquals(400, senzaPassword.getResponse().getStatus());
    }

    @Test
    @DisplayName("Chi toglie una passkey resta connesso su questo dispositivo; gli altri dispositivi no")
    void rimozionePasskey() throws Exception {
        Account account = client.nuovoAccount("OPT");
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        String passkey = client.registra(client.accediConPassword(account), dispositivo, "Telefono");
        MvcResult questo = dalModulo(account, true);
        Cookie altro = cookieDispositivo(dalModulo(account, true));
        Cookie cookie = cookieDispositivo(questo);

        MvcResult rimossa = mvc.perform(post(ClientPasskey.RIMOZIONE, passkey).session(sessione(questo)).with(csrf())
                .cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                .content(ClientPasskey.json(Map.of("password", PASSWORD)))).andReturn();

        assertEquals(204, rimossa.getResponse().getStatus());
        assertEquals("/opt/dashboard", riapri(cookie).getResponse().getRedirectedUrl());
        assertNonRipristina(altro);
    }

    // supporto

    private MvcResult dalModulo(Account account, boolean restaConnesso) throws Exception {
        var richiesta = post("/login").with(csrf()).param("username", account.email()).param("password", PASSWORD);
        if (restaConnesso) {
            richiesta.param("resta-connesso", "on");
        }
        return mvc.perform(richiesta).andReturn();
    }

    private MvcResult dalJson(Account account, String restaConnesso) throws Exception {
        String extra = restaConnesso == null ? "" : ", \"restaConnesso\": " + restaConnesso;
        return mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"" + account.email() + "\", \"password\": \"" + PASSWORD + "\"" + extra + "}"))
                .andReturn();
    }

    /** Riapertura di PICUS: nessuna sessione, solo il cookie del dispositivo. */
    private MvcResult riapri(Cookie cookie) throws Exception {
        return mvc.perform(get("/").cookie(cookie).accept(MediaType.TEXT_HTML)).andReturn();
    }

    private void assertNonRipristina(Cookie cookie) throws Exception {
        MvcResult esito = riapri(cookie);
        assertTrue(esito.getResponse().getRedirectedUrl().endsWith("/login"), "si torna alla pagina di accesso");
        MockHttpSession sessione = sessione(esito);
        assertFalse(sessione != null && autenticata(sessione));
    }

    private static String conRestaConnesso(String corpo) {
        return corpo.substring(0, corpo.lastIndexOf('}')) + ", \"restaConnesso\": true}";
    }

    private static Cookie cookieDispositivo(MvcResult esito) {
        return esito.getResponse().getCookie(COOKIE);
    }

    private static String intestazioneCookie(MockHttpServletResponse risposta) {
        return risposta.getHeaders(HttpHeaders.SET_COOKIE).stream().filter(valore -> valore.startsWith(COOKIE + "="))
                .findFirst().orElseThrow();
    }

    private long dispositivi(Account account) {
        return jdbc.queryForObject("select count(*) from utenze_accessi_persistenti where account_id = ?",
                Long.class, account.id());
    }

    private String impronta(Account account) {
        return jdbc.queryForObject("select impronta from utenze_accessi_persistenti where account_id = ?",
                String.class, account.id());
    }

    private Instant scadenza(Account account) {
        return jdbc.queryForObject("select scadenza from utenze_accessi_persistenti where account_id = ?",
                OffsetDateTime.class, account.id()).toInstant();
    }

    private boolean valoreNelDatabase(String valore) {
        String segreto = valore.substring(valore.indexOf('.') + 1);
        return jdbc.queryForObject("select count(*) from utenze_accessi_persistenti where impronta = ? "
                + "or impronta_precedente = ?", Long.class, segreto, segreto) > 0;
    }
}
