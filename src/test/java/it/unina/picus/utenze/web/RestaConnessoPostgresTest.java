package it.unina.picus.utenze.web;

import static it.unina.picus.utenze.web.ClientPasskey.PASSWORD;
import static it.unina.picus.utenze.web.ClientPasskey.autenticata;
import static it.unina.picus.utenze.web.ClientPasskey.sessione;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService;
import it.unina.picus.utenze.web.ClientPasskey.Account;

import jakarta.servlet.http.Cookie;

/*
Accesso persistente sul dispositivo (#532, #533, #535), automatico a ogni accesso, con la catena di sicurezza
reale e PostgreSQL reale.
Il «dispositivo» del test è il solo cookie PICUS_RESTA_CONNESSO: una richiesta senza la sessione di prima equivale
alla riapertura di PICUS dopo la chiusura completa del browser o dell'app.
Tecniche: classi di equivalenza su ruoli, modi di accesso (modulo, JSON, passkey) e motivi di invalidazione
(uscita, cambio e recupero della password, revoca, scadenza, segreto copiato); valori limite sulla tolleranza della
rotazione; transizioni di stato del dispositivo (emesso, ruotato, dimenticato).
*/
@DisplayName("Resta connesso sul dispositivo personale su PostgreSQL (#532)")
@IntegrazionePostgresql
@Tag("task-535")
@Tag("US-532")
class RestaConnessoPostgresTest {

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

    @ParameterizedTest(name = "{0}: il modulo di accesso consegna sempre il cookie del dispositivo")
    @ValueSource(strings = {"BANCO", "OPT", "OPERATORE"})
    void emissioneDalModulo(String ruolo) throws Exception {
        Account account = client.nuovoAccount(ruolo);

        MvcResult esito = dalModulo(account);

        assertThat(esito.getResponse().getRedirectedUrl()).isEqualTo("/");
        Cookie cookie = cookieDispositivo(esito);
        assertThat(cookie).as("senza scegliere nulla arriva il cookie del dispositivo").isNotNull();
        assertThat(cookie.getMaxAge()).isEqualTo(TRENTA_GIORNI);
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getPath()).isEqualTo("/");
        String intestazione = intestazioneCookie(esito.getResponse());
        assertThat(intestazione).as(intestazione).contains("SameSite=Lax");
        assertThat(intestazione).as(intestazione).contains("Secure");
        assertThat(dispositivi(account)).isEqualTo(1);
        assertThat(valoreNelDatabase(cookie.getValue())).as("il segreto in chiaro non finisce nel database").isFalse();
    }

    @Test
    @DisplayName("La pagina di accesso non chiede di restare connessi: niente casella né nota sul dispositivo")
    void paginaSenzaOpzione() throws Exception {
        String pagina = mvc.perform(get("/login")).andReturn().getResponse().getContentAsString();

        assertThat(pagina).contains("id=\"formLogin\"")
                .doesNotContain("resta-connesso", "restaConnesso", "Resta connesso", "condiviso");
    }

    @Test
    @DisplayName("Anche il login JSON connette sempre il dispositivo")
    void emissioneDalJson() throws Exception {
        Account account = client.nuovoAccount("OPERATORE");

        MvcResult esito = dalJson(account);

        assertThat(esito.getResponse().getStatus()).isEqualTo(204);
        assertThat(cookieDispositivo(esito)).isNotNull();
        assertThat(dispositivi(account)).isEqualTo(1);
    }

    @Tag("blackbox")
    @ParameterizedTest(name = "{0} · dopo il login con passkey il solo cookie riapre l’area del ruolo")
    @ValueSource(strings = {"BANCO", "OPT", "OPERATORE"})
    void emissioneConPasskey(String ruolo) throws Exception {
        Account account = client.nuovoAccount(ruolo);
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(account), dispositivo, "Telefono");

        MvcResult esito = client.accediConPasskey(dispositivo);

        assertThat(esito.getResponse().getStatus()).as("passkey accettata").isEqualTo(HttpStatus.NO_CONTENT.value());
        Cookie cookie = cookieDispositivo(esito);
        assertThat(cookie).as("cookie ricevuto senza adesione separata").isNotNull();
        assertThat(cookie.getMaxAge()).as("durata dopo l’accesso con passkey").isEqualTo(TRENTA_GIORNI);
        MvcResult riaperta = riapri(cookie);
        String area = ClientPasskey.AREE.get(ruolo);
        assertThat(riaperta.getResponse().getRedirectedUrl()).as("area alla riapertura").isEqualTo(area);
        mvc.perform(get(area).session(sessione(riaperta))).andExpect(status().isOk());
    }

    @ParameterizedTest(name = "pagina aperta prima dell''aggiornamento, restaConnesso={0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("Una pagina di accesso aperta prima dell'aggiornamento invia ancora restaConnesso: la passkey entra")
    void passkeyDaPaginaPrecedente(boolean scelta) throws Exception {
        Account account = client.nuovoAccount("OPT");
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(account), dispositivo, "Telefono");
        MockHttpSession anonima = new MockHttpSession();
        String corpo = conCampo(dispositivo.firma(client.opzioniAccessoValide(anonima)), "\"restaConnesso\": " + scelta);

        MvcResult esito = conPasskey(anonima, null, corpo);

        assertThat(esito.getResponse().getStatus()).isEqualTo(204);
        assertThat(cookieDispositivo(esito)).as("il dispositivo resta connesso qualunque fosse la scelta").isNotNull();
    }

    @Test
    @DisplayName("L'accesso con passkey rifiuta ancora i campi estranei al contratto")
    void passkeyConCampoEstraneo() throws Exception {
        Account account = client.nuovoAccount("OPT");
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(account), dispositivo, "Telefono");
        MockHttpSession anonima = new MockHttpSession();
        String corpo = conCampo(dispositivo.firma(client.opzioniAccessoValide(anonima)), "\"ricordami\": true");

        MvcResult esito = conPasskey(anonima, null, corpo);

        assertThat(esito.getResponse().getStatus()).isEqualTo(400);
        assertThat(cookieDispositivo(esito)).isNull();
    }

    @Test
    @DisplayName("Anche il login JSON accetta il restaConnesso inviato da una pagina aperta prima dell'aggiornamento")
    void jsonDaPaginaPrecedente() throws Exception {
        Account account = client.nuovoAccount("OPERATORE");

        MvcResult esito = mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"" + account.email() + "\", \"password\": \"" + PASSWORD
                        + "\", \"restaConnesso\": false}"))
                .andReturn();

        assertThat(esito.getResponse().getStatus()).isEqualTo(204);
        assertThat(cookieDispositivo(esito)).isNotNull();
    }

    @Test
    @DisplayName("Un nuovo accesso dallo stesso browser sostituisce il dispositivo: il cookie di prima non vale più")
    void nuovoAccessoSostituisceIlDispositivo() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie cookie = cookieDispositivo(dalModulo(account));

        MvcResult esito = mvc.perform(post("/login").with(csrf()).cookie(cookie)
                .param("username", account.email()).param("password", PASSWORD)).andReturn();

        Cookie nuovo = cookieDispositivo(esito);
        assertThat(nuovo.getMaxAge()).isEqualTo(TRENTA_GIORNI);
        assertThat(nuovo.getValue()).isNotEqualTo(cookie.getValue());
        assertThat(dispositivi(account)).as("uno solo: quello nuovo").isEqualTo(1);
        assertNonRipristina(cookie);
        assertThat(riapri(nuovo).getResponse().getRedirectedUrl()).isEqualTo("/opt/dashboard");
    }

    @ParameterizedTest(name = "nuovo accesso con password da una sessione aperta dal dispositivo, {0}")
    @ValueSource(strings = {"con il cookie del dispositivo", "senza il cookie del dispositivo"})
    void nuovoAccessoDaSessioneDelDispositivo(String caso) throws Exception {
        Account account = client.nuovoAccount("OPT");
        MvcResult riaperta = riapri(cookieDispositivo(dalModulo(account)));
        MockHttpSession sessione = sessione(riaperta);
        var accesso = post("/login").with(csrf()).session(sessione)
                .param("username", account.email()).param("password", PASSWORD);
        if (caso.startsWith("con")) {
            accesso.cookie(cookieDispositivo(riaperta));
        }

        MvcResult esito = mvc.perform(accesso).andReturn();

        MockHttpSession nuova = sessione(esito);
        assertThat(autenticata(nuova)).isTrue();
        assertThat(dispositivi(account)).as("il dispositivo di prima è dimenticato, resta solo il nuovo").isEqualTo(1);
        assertThat(mvc.perform(get("/opt/dashboard").session(nuova)).andReturn().getResponse().getStatus())
                .as("la nuova sessione ordinaria resta aperta").isEqualTo(200);
    }

    @ParameterizedTest(name = "nuovo accesso con passkey da una sessione aperta dal dispositivo, {0}")
    @ValueSource(strings = {"con il cookie del dispositivo", "senza il cookie del dispositivo"})
    void nuovoAccessoConPasskeyDaSessioneDelDispositivo(String caso) throws Exception {
        Account account = client.nuovoAccount("OPT");
        AutenticatoreVirtuale passkey = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(account), passkey, "Telefono");
        MvcResult riaperta = riapri(cookieDispositivo(dalModulo(account)));
        MockHttpSession sessione = sessione(riaperta);
        Cookie cookie = caso.startsWith("con") ? cookieDispositivo(riaperta) : null;
        long prima = dispositivi(account);

        client.opzioniAccessoValide(sessione);
        MvcResult respinto = conPasskey(sessione, cookie, "{\"credenziale\": {}}");
        assertThat(respinto.getResponse().getStatus()).isEqualTo(401);
        assertThat(dispositivi(account)).as("una passkey respinta non tocca il dispositivo").isEqualTo(prima);

        MvcResult esito = conPasskey(sessione, cookie, passkey.firma(client.opzioniAccessoValide(sessione)));

        assertThat(esito.getResponse().getStatus()).isEqualTo(204);
        MockHttpSession nuova = sessione(esito);
        assertThat(autenticata(nuova)).isTrue();
        assertThat(dispositivi(account)).as("il dispositivo di prima è sostituito dal nuovo").isEqualTo(prima);
        assertNonRipristina(cookieDispositivo(riaperta));
        assertThat(mvc.perform(get("/opt/dashboard").session(nuova)).andReturn().getResponse().getStatus())
                .as("la nuova sessione resta aperta").isEqualTo(200);
    }

    @Test
    @DisplayName("Un nuovo accesso su una sessione quasi finita vale una durata intera")
    void nuovoAccessoFaRipartireLaDurata() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession sessione = sessione(dalModulo(account));
        mvc.perform(get("/opt/dashboard").session(sessione)).andReturn();
        long quasiFinita = Instant.now().minus(Duration.ofHours(8)).plusSeconds(60).toEpochMilli();
        sessione.setAttribute(VerificaSessioneFilter.INIZIO_SESSIONE, quasiFinita);

        MockHttpSession nuova = sessione(mvc.perform(post("/login").with(csrf()).session(sessione)
                .param("username", account.email()).param("password", PASSWORD)).andReturn());
        mvc.perform(get("/opt/dashboard").session(nuova)).andExpect(status().isOk());

        assertThat((Long) nuova.getAttribute(VerificaSessioneFilter.INIZIO_SESSIONE))
                .isGreaterThan(Instant.now().minus(Duration.ofMinutes(5)).toEpochMilli());
    }

    // ripristino

    @ParameterizedTest(name = "{0}: riaprendo PICUS si torna nella propria area e il segreto cambia")
    @ValueSource(strings = {"BANCO", "OPT", "OPERATORE"})
    void ripristino(String ruolo) throws Exception {
        Account account = client.nuovoAccount(ruolo);
        Cookie cookie = cookieDispositivo(dalModulo(account));
        Instant scadenzaPrima = scadenza(account);

        MvcResult riaperta = riapri(cookie);

        assertThat(riaperta.getResponse().getRedirectedUrl()).isEqualTo("/" + ruolo.toLowerCase() + "/dashboard");
        MockHttpSession sessione = sessione(riaperta);
        assertThat(autenticata(sessione)).as("il ripristino apre una sessione autenticata").isTrue();
        Cookie ruotato = cookieDispositivo(riaperta);
        assertThat(ruotato).isNotNull();
        assertThat(ruotato.getValue()).isNotEqualTo(cookie.getValue());
        assertThat(ruotato.getMaxAge()).as("30 giorni dall'ultimo utilizzo").isEqualTo(TRENTA_GIORNI);
        assertThat(scadenza(account).isBefore(scadenzaPrima)).as("la scadenza si sposta in avanti").isFalse();
        assertThat(mvc.perform(get("/" + ruolo.toLowerCase() + "/dashboard").session(sessione)).andReturn()
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(dispositivi(account)).as("la rotazione non crea un secondo dispositivo").isEqualTo(1);
    }

    @Test
    @DisplayName("Senza cookie, riaprendo PICUS si torna alla pagina di accesso")
    void senzaCookie() throws Exception {
        MvcResult esito = mvc.perform(get("/").accept(MediaType.TEXT_HTML)).andReturn();
        assertThat(esito.getResponse().getRedirectedUrl()).endsWith("/login");
    }

    @Test
    @DisplayName("Una API chiamata dopo la riapertura riceve i dati, non 401")
    void ripristinoDaApi() throws Exception {
        Cookie cookie = cookieDispositivo(dalModulo(client.nuovoAccount("OPT")));

        MvcResult esito = mvc.perform(get("/api/notifiche").cookie(cookie).accept(MediaType.APPLICATION_JSON))
                .andReturn();

        assertThat(esito.getResponse().getStatus()).isEqualTo(200);
        assertThat(autenticata(sessione(esito))).isTrue();
    }

    @Test
    @DisplayName("Una sessione oltre la durata massima si riapre dal dispositivo invece di chiudersi")
    void sessioneScadutaSiRipristina() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MvcResult accesso = dalModulo(account);
        Cookie cookie = cookieDispositivo(accesso);
        MockHttpSession vecchia = sessione(accesso);
        mvc.perform(get("/opt/dashboard").session(vecchia)).andReturn();
        vecchia.setAttribute(VerificaSessioneFilter.INIZIO_SESSIONE,
                Instant.now().minus(Duration.ofHours(9)).toEpochMilli());

        MvcResult esito = mvc.perform(get("/opt/dashboard").session(vecchia).cookie(cookie)).andReturn();

        assertThat(esito.getResponse().getStatus()).isEqualTo(200);
        assertThat(vecchia.isInvalid()).as("la sessione scaduta si chiude").isTrue();
        MockHttpSession nuova = sessione(esito);
        assertThat(nuova.getId()).isNotEqualTo(vecchia.getId());
        assertThat(autenticata(nuova)).isTrue();
    }

    @Test
    @DisplayName("Le schede riaperte insieme: il segreto appena sostituito vale ancora, senza un'altra rotazione")
    void richiesteContemporanee() throws Exception {
        Cookie cookie = cookieDispositivo(dalModulo(client.nuovoAccount("OPT")));
        assertThat(cookieDispositivo(riapri(cookie))).isNotNull();

        MvcResult seconda = riapri(cookie);

        assertThat(seconda.getResponse().getRedirectedUrl()).isEqualTo("/opt/dashboard");
        assertThat(cookieDispositivo(seconda)).as("il cookie già ruotato dalla prima richiesta resta valido").isNull();
    }

    @Test
    @DisplayName("Il flusso degli aggiornamenti e le riletture automatiche non riaprono la sessione")
    void richiesteAutomatiche() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie cookie = cookieDispositivo(dalModulo(account));
        String improntaPrima = impronta(account);

        MvcResult flusso = mvc.perform(get("/api/eventi").cookie(cookie)
                .accept(MediaType.TEXT_EVENT_STREAM)).andReturn();
        MvcResult rilettura = mvc.perform(get("/api/notifiche").cookie(cookie)
                .header(VerificaSessioneFilter.LETTURA_AUTOMATICA, "1").accept(MediaType.APPLICATION_JSON)).andReturn();

        assertThat(flusso.getResponse().getStatus()).isEqualTo(401);
        assertThat(rilettura.getResponse().getStatus()).isEqualTo(401);
        assertThat(impronta(account)).as("il dispositivo non viene usato").isEqualTo(improntaPrima);
        assertThat(riapri(cookie).getResponse().getRedirectedUrl()).as("e resta valido").isEqualTo("/opt/dashboard");
    }

    // invalidazione

    @Test
    @DisplayName("L'uscita dimentica il dispositivo e cancella il cookie")
    void uscita() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MvcResult accesso = dalModulo(account);
        Cookie cookie = cookieDispositivo(accesso);

        MvcResult uscita = mvc.perform(post("/logout").with(csrf()).session(sessione(accesso)).cookie(cookie))
                .andReturn();

        assertThat(uscita.getResponse().getRedirectedUrl()).isEqualTo("/login?logout");
        assertThat(cookieDispositivo(uscita).getMaxAge()).isZero();
        assertThat(dispositivi(account)).isZero();
        assertNonRipristina(cookie);
    }

    @Test
    @DisplayName("L'uscita da un dispositivo lascia connessi gli altri dello stesso account")
    void uscitaDaUnSoloDispositivo() throws Exception {
        Account account = client.nuovoAccount("OPERATORE");
        MvcResult telefono = dalModulo(account);
        Cookie computer = cookieDispositivo(dalModulo(account));

        mvc.perform(post("/api/auth/logout").with(csrf()).session(sessione(telefono))
                .cookie(cookieDispositivo(telefono))).andReturn();

        assertThat(dispositivi(account)).isEqualTo(1);
        assertThat(riapri(computer).getResponse().getRedirectedUrl()).isEqualTo("/operatore/dashboard");
    }

    @ParameterizedTest(name = "uscita {0}: si chiudono le altre sessioni dello stesso dispositivo, non degli altri")
    @ValueSource(strings = {"con il cookie del dispositivo", "senza il cookie del dispositivo"})
    void uscitaChiudeLeSessioniDelDispositivo(String caso) throws Exception {
        Account account = client.nuovoAccount("OPT");
        MvcResult accesso = dalModulo(account);
        Cookie telefono = cookieDispositivo(accesso);
        MvcResult accessoComputer = dalModulo(account);
        MockHttpSession sessioneComputer = sessione(accessoComputer);
        MvcResult prima = riapri(telefono);
        MvcResult seconda = riapri(telefono);
        MockHttpSession primaScheda = sessione(prima);
        MockHttpSession secondaScheda = sessione(seconda);
        assertThat(secondaScheda.getId()).as("due ripristini concorrenti, due sessioni")
                .isNotEqualTo(primaScheda.getId());

        var uscita = post("/logout").with(csrf()).session(primaScheda);
        if (caso.startsWith("con")) {
            uscita.cookie(cookieDispositivo(prima));
        }
        mvc.perform(uscita).andReturn();

        for (MockHttpSession chiusa : List.of(secondaScheda, sessione(accesso))) {
            MvcResult pagina = mvc.perform(get("/opt/dashboard").session(chiusa).accept(MediaType.TEXT_HTML))
                    .andReturn();
            assertThat(pagina.getResponse().getRedirectedUrl()).as("la sessione del dispositivo è chiusa")
                    .endsWith("/login");
            assertThat(chiusa.isInvalid()).isTrue();
        }
        MvcResult api = mvc.perform(get("/api/notifiche").session(secondaScheda).accept(MediaType.APPLICATION_JSON))
                .andReturn();
        assertThat(api.getResponse().getStatus()).isEqualTo(401);
        assertThat(mvc.perform(get("/opt/dashboard").session(sessioneComputer)).andReturn().getResponse().getStatus())
                .as("l'altro dispositivo resta connesso").isEqualTo(200);
        assertThat(dispositivi(account)).isEqualTo(1);
        assertThat(riapri(cookieDispositivo(accessoComputer)).getResponse().getRedirectedUrl())
                .isEqualTo("/opt/dashboard");
    }

    @Test
    @DisplayName("Un cambio della password rende inutilizzabili i dispositivi dell'account")
    void cambioPassword() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie cookie = cookieDispositivo(dalModulo(account));

        jdbc.update("update utenze_account set password_hash = ?, versione_credenziali = versione_credenziali + 1 "
                + "where id = ?", encoder.encode("Password-nuova-532"), account.id());

        assertNonRipristina(cookie);
        assertThat(dispositivi(account)).as("il dispositivo non più valido viene dimenticato").isZero();
    }

    @Test
    @Tag("blackbox")
    @DisplayName("Completato il recupero, né il dispositivo con password né quello con passkey riaprono l’area")
    void recuperoPasswordSuDueDispositivi(@Autowired RecuperoPasswordService recupero) throws Exception {
        Account account = client.nuovoAccount("OPT");
        MvcResult computer = dalModulo(account);
        AutenticatoreVirtuale passkey = client.nuovoAutenticatore();
        client.registra(sessione(computer), passkey, "Telefono");
        Cookie telefono = cookieDispositivo(client.accediConPasskey(passkey));
        assertThat(telefono).as("ripristino disponibile sul telefono dopo la passkey").isNotNull();
        Cookie portatile = cookieDispositivo(computer);
        assertThat(portatile).as("ripristino indipendente sul computer").isNotNull();
        assertThat(portatile.getValue()).as("due dispositivi distinti").isNotEqualTo(telefono.getValue());
        var link = recupero.preparaLink(account.email()).orElseThrow();
        recupero.confermaConsegna(link.idLink());
        String corpo = ClientPasskey.json(Map.of("token", link.tokenInChiaro(), "nuovaPassword", "Password-nuova-535"));

        mvc.perform(post("/api/auth/recupera/conferma").with(csrf())
                .with(richiesta -> {
                    richiesta.setRemoteAddr("203.0.113.53");
                    return richiesta;
                })
                .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isOk());

        assertNonRipristina(portatile);
        assertNonRipristina(telefono);
    }

    @Test
    @DisplayName("La revoca dell'utenza elimina subito tutti i dispositivi dell'account")
    void revoca() throws Exception {
        Account account = client.nuovoAccount("OPERATORE");
        Cookie cookie = cookieDispositivo(dalModulo(account));
        cookieDispositivo(dalModulo(account));
        assertThat(dispositivi(account)).isEqualTo(2);
        Account banco = client.nuovoAccount("BANCO");

        amministrazione.revocaUtenzaOperatore(new IdentitaAutenticata(banco.id(), RuoloUtente.BANCO), account.id());

        assertThat(dispositivi(account)).isZero();
        assertNonRipristina(cookie);
    }

    @Test
    @DisplayName("Un account non più attivo non si riapre neppure con un dispositivo ancora nel database")
    void accountNonAttivo() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie cookie = cookieDispositivo(dalModulo(account));
        client.revocaStato(account);

        assertNonRipristina(cookie);
        assertThat(dispositivi(account)).isZero();
    }

    @Test
    @DisplayName("Dopo 30 giorni senza utilizzo il dispositivo non riapre la sessione")
    void scadenza() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie cookie = cookieDispositivo(dalModulo(account));
        jdbc.update("update utenze_accessi_persistenti set creato_il = now() - interval '31 days', "
                + "scadenza = now() - interval '1 second' where account_id = ?",
                account.id());

        assertNonRipristina(cookie);
        assertThat(dispositivi(account)).isZero();
    }

    @Test
    @DisplayName("Il segreto sostituito oltre la tolleranza è un cookie copiato: il dispositivo viene dimenticato")
    void segretoCopiato() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie copiato = cookieDispositivo(dalModulo(account));
        Cookie legittimo = cookieDispositivo(riapri(copiato));
        jdbc.update("update utenze_accessi_persistenti set ruotato_il = now() - interval '31 seconds' "
                + "where account_id = ?", account.id());

        assertNonRipristina(copiato);
        assertThat(dispositivi(account)).isZero();
        assertNonRipristina(legittimo);
    }

    @Test
    @DisplayName("Cookie illeggibili o inventati non aprono sessioni e vengono cancellati")
    void cookieNonValidi() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Cookie vero = cookieDispositivo(dalModulo(account));
        String id = vero.getValue().substring(0, vero.getValue().indexOf('.'));
        List<String> valori = List.of("x", "senza-punto", UUID.randomUUID() + "." + "A".repeat(43),
                id + "." + "A".repeat(43), id + ".corto", "non-uuid." + "A".repeat(43), id + "." + "!".repeat(43));

        for (String valore : valori) {
            MvcResult esito = riapri(new Cookie(COOKIE, valore));
            assertThat(esito.getResponse().getRedirectedUrl()).as(valore).endsWith("/login");
            assertThat(cookieDispositivo(esito).getMaxAge()).as(valore).isZero();
        }
        assertThat(dispositivi(account)).as("un segreto sbagliato per un dispositivo esistente lo fa dimenticare")
                .isZero();
    }

    // operazioni sensibili

    @Test
    @DisplayName("Dopo il ripristino gestire le passkey chiede ancora la password dell'account")
    void passkeyChiedonoLaPassword() throws Exception {
        Cookie cookie = cookieDispositivo(dalModulo(client.nuovoAccount("OPT")));
        MockHttpSession ripristinata = sessione(riapri(cookie));

        MvcResult senzaPassword = client.opzioniRegistrazione(ripristinata, "sbagliata", "Telefono");

        assertThat(senzaPassword.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("Chi toglie una passkey resta connesso su questo dispositivo; gli altri dispositivi no")
    void rimozionePasskey() throws Exception {
        Account account = client.nuovoAccount("OPT");
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        String passkey = client.registra(client.accediConPassword(account), dispositivo, "Telefono");
        MvcResult questo = dalModulo(account);
        Cookie altro = cookieDispositivo(dalModulo(account));
        Cookie cookie = cookieDispositivo(questo);

        MvcResult rimossa = mvc.perform(post(ClientPasskey.RIMOZIONE, passkey).session(sessione(questo)).with(csrf())
                .cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                .content(ClientPasskey.json(Map.of("password", PASSWORD)))).andReturn();

        assertThat(rimossa.getResponse().getStatus()).isEqualTo(204);
        assertThat(riapri(cookie).getResponse().getRedirectedUrl()).isEqualTo("/opt/dashboard");
        assertNonRipristina(altro);
    }

    // supporto

    private MvcResult dalModulo(Account account) throws Exception {
        return mvc.perform(post("/login").with(csrf()).param("username", account.email()).param("password", PASSWORD))
                .andReturn();
    }

    private MvcResult dalJson(Account account) throws Exception {
        return mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"" + account.email() + "\", \"password\": \"" + PASSWORD + "\"}"))
                .andReturn();
    }

    /** Aggiunge un campo al corpo JSON della passkey, come lo inviava la pagina di accesso di #536. */
    private static String conCampo(String corpo, String campo) {
        return corpo.substring(0, corpo.lastIndexOf('}')) + ", " + campo + "}";
    }

    private MvcResult conPasskey(MockHttpSession sessione, Cookie cookie, String corpo) throws Exception {
        var richiesta = post("/api/auth/passkey/accesso").session(sessione).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(corpo);
        if (cookie != null) {
            richiesta.cookie(cookie);
        }
        return mvc.perform(richiesta).andReturn();
    }

    /** Riapertura di PICUS: nessuna sessione, solo il cookie del dispositivo. */
    private MvcResult riapri(Cookie cookie) throws Exception {
        return mvc.perform(get("/").cookie(cookie).accept(MediaType.TEXT_HTML)).andReturn();
    }

    private void assertNonRipristina(Cookie cookie) throws Exception {
        MvcResult esito = riapri(cookie);
        assertThat(esito.getResponse().getRedirectedUrl()).as("si torna alla pagina di accesso").endsWith("/login");
        assertThat(autenticata(sessione(esito))).as("nessuna sessione autenticata alla riapertura").isFalse();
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
