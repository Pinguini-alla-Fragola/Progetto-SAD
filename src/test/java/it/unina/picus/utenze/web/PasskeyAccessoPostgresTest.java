package it.unina.picus.utenze.web;

import it.unina.picus.shared.IntegrazionePostgresql;
import static it.unina.picus.utenze.web.ClientPasskey.AREE;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_CREDENZIALE_NON_OGGETTO;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_FORMATO_NON_VALIDO;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_REGISTRAZIONE_NON_RIUSCITA;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_TROPPO_GRANDE;
import static it.unina.picus.utenze.web.ClientPasskey.PASSWORD;
import static it.unina.picus.utenze.web.ClientPasskey.assertAccessoNegato;
import static it.unina.picus.utenze.web.ClientPasskey.assertErrore;
import static it.unina.picus.utenze.web.ClientPasskey.autenticata;
import static it.unina.picus.utenze.web.ClientPasskey.sessione;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService;
import it.unina.picus.utenze.web.ClientPasskey.Account;

/*
Collaudo delle passkey (#318, User Story #259), parte 2: accesso per ruolo, credenziali non valide, account revocato,
ritorno all'accesso con email e password e dati trattati, con la catena di Spring Security reale, PostgreSQL reale e
la libreria WebAuthn del server. Il dispositivo è AutenticatoreVirtuale.

Criteri della #259 coperti qui:
- CA-2 accesso con passkey: sessione aperta e area del proprio ruolo, per i tre ruoli; flag di backup aggiornati;
- CA-3 passkey non valida o di un account revocato: accesso negato, nessuna sessione, stesso messaggio per ogni causa;
- CA-4 passkey indisponibile, cerimonia annullata o rifiutata: restano login con password e recupero;
- CA-6 il server riceve e conserva solo la parte pubblica della credenziale: niente chiavi private nelle richieste,
  nel database o nei log.
Registrazione, annullamento e rimozione: PasskeyRegistrazioneRimozionePostgresTest.

Tecniche: classi di equivalenza sui ruoli e sulle manipolazioni della risposta del dispositivo (una per verifica:
firma, verifica utente, origine, frame, dominio, user handle, sfida, contatore), confronto testuale dei corpi di
errore per dimostrare che le cause non si distinguono, controlli positivi accanto ai dinieghi e verifica dello stato
nel database dopo ogni tentativo.
*/
@DisplayName("Passkey: accesso per ruolo, credenziali non valide, revoca e fallback su PostgreSQL (#318)")
@ExtendWith(OutputCaptureExtension.class)
@IntegrazionePostgresql
class PasskeyAccessoPostgresTest {

    /** Nuova password scelta dal link di recupero: rispetta la regola delle password. */
    private static final String NUOVA_PASSWORD = "Password-nuova-318";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private LimitatoreAccessi limitatore;
    @Autowired
    private RecuperoPasswordService recupero;
    @Value("${picus.app.base-url}")
    private String origine;

    private ClientPasskey client;

    @BeforeEach
    void prepara() {
        limitatore.azzeraTutto();
        client = new ClientPasskey(mvc, jdbc, encoder.encode(PASSWORD), origine);
    }

    // accesso per ruolo

    @ParameterizedTest(name = "CA-2 · {0}: la passkey apre una nuova sessione con l'area del proprio ruolo")
    @ValueSource(strings = {"BANCO", "OPT", "OPERATORE"})
    void accessoPerRuolo(String ruolo) throws Exception {
        Account account = client.nuovoAccount(ruolo);
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(account), dispositivo, "Telefono");
        MockHttpSession anonima = new MockHttpSession();
        String idAnonima = anonima.getId();

        String opzioni = client.opzioniAccessoValide(anonima);

        assertEquals("localhost", JsonPath.read(opzioni, "$.publicKey.rpId"));
        assertEquals("required", JsonPath.read(opzioni, "$.publicKey.userVerification"));
        List<Object> consentite = JsonPath.read(opzioni, "$.publicKey..allowCredentials[*]");
        assertTrue(consentite.isEmpty(), "accesso senza email: nessuna credenziale indicata dal server");
        assertFalse(opzioni.contains(account.email()), "le opzioni anonime non rivelano account");

        MvcResult esito = client.accedi(anonima, dispositivo.firma(opzioni));

        assertEquals(204, esito.getResponse().getStatus());
        assertEquals("", esito.getResponse().getContentAsString());
        MockHttpSession sessione = sessione(esito);
        assertNotNull(sessione);
        assertNotEquals(idAnonima, sessione.getId(), "l'accesso apre una sessione nuova");
        assertTrue(autenticata(sessione));
        for (Map.Entry<String, String> area : AREE.entrySet()) {
            int atteso = area.getKey().equals(ruolo) ? 200 : 403;
            assertEquals(atteso, client.statoDi(area.getValue(), sessione), "area " + area.getKey());
        }
        String elenco = client.elenco(sessione).getResponse().getContentAsString();
        assertNotNull(JsonPath.read(elenco, "$[0].ultimoUsoIl"), "l'elenco mostra l'ultimo uso");
        assertTrue(client.usoSalvato(dispositivo).startsWith("1|"), "contatore delle firme aggiornato");
    }

    @Test
    @DisplayName("CA-2 · accessi successivi con la stessa passkey riescono e il contatore avanza")
    void accessiSuccessivi() throws Exception {
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(client.nuovoAccount("OPT")), dispositivo, "Telefono");

        for (int volta = 1; volta <= 3; volta++) {
            assertEquals(204, client.accediConPasskey(dispositivo).getResponse().getStatus(), "accesso n. " + volta);
        }
        assertTrue(client.usoSalvato(dispositivo).startsWith("3|"));
    }

    @Test
    @DisplayName("CA-2 · flag di backup BE e BS: salvati alla registrazione e aggiornati all'accesso")
    void flagDiBackup() throws Exception {
        Account account = client.nuovoAccount("OPT");
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore().conBackup(true, false);
        client.registra(client.accediConPassword(account), dispositivo, "Telefono");
        assertEquals(Map.of("backup_idoneo", true, "backup_attivo", false), flagBackup(account));

        // Nel frattempo il dispositivo ha sincronizzato la passkey: l'accesso aggiorna il flag BS.
        dispositivo.conBackup(true, true);
        assertEquals(204, client.accediConPasskey(dispositivo).getResponse().getStatus());

        assertEquals(Map.of("backup_idoneo", true, "backup_attivo", true), flagBackup(account));
    }

    @Test
    @DisplayName("CA-2 · entrando da un link, dopo la passkey si riapre la pagina chiesta prima dell'accesso")
    void ripresaDellaPaginaRichiesta() throws Exception {
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(client.nuovoAccount("OPT")), dispositivo, "Telefono");
        MockHttpSession anonima = new MockHttpSession();
        String pagina = "/comunicazioni/" + UUID.randomUUID() + "?da=email";

        MvcResult rimandata = mvc.perform(get(pagina).session(anonima).accept(MediaType.TEXT_HTML)).andReturn();
        assertEquals(302, rimandata.getResponse().getStatus());
        assertTrue(rimandata.getResponse().getRedirectedUrl().endsWith("/login"), "senza sessione si passa dal login");

        MvcResult esito = client.accedi(anonima, dispositivo.firma(client.opzioniAccessoValide(anonima)));

        assertEquals(200, esito.getResponse().getStatus());
        assertEquals(pagina, JsonPath.read(esito.getResponse().getContentAsString(), "$.destinazione"));
        assertTrue(autenticata(sessione(esito)));
    }

    @ParameterizedTest(name = "CA-2 · pagina da riprendere [{0}{1}] → [{2}]")
    @CsvSource(nullValues = "-", value = {
        "/comunicazioni/42, -, /comunicazioni/42",
        "/opt/dashboard, vista=archivio, /opt/dashboard?vista=archivio",
        "//altro.example/x, -, -",
        "/\\altro.example/x, -, -",
        "https://altro.example/x, -, -",
        "comunicazioni/42, -, -",
        "-, -, -"
    })
    void soloPagineInterne(String percorso, String query, String atteso) {
        assertEquals(Optional.ofNullable(atteso), AccessoPasskeyController.paginaInterna(percorso, query));
    }

    private Map<String, Object> flagBackup(Account account) {
        return jdbc.queryForMap("select backup_idoneo, backup_attivo from utenze_passkey where account_id = ?",
            account.id());
    }

    // credenziali non valide

    /**
     * Risposte del dispositivo da respingere, una per verifica del server.
     */
    enum AccessoNonValido {
        /**
         * Passkey mai registrata in PICUS.
         */
        SCONOSCIUTA((client, registrato) -> client.nuovoAutenticatore()),
        FIRMA_ALTERATA((client, registrato) -> registrato.clona().conFirmaAlterata()),
        FIRMA_VUOTA((client, registrato) -> registrato.clona().conFirma(new byte[0])),
        /**
         * Byte che non sono una firma DER: il server li respinge come ogni firma non valida, mai con un 500.
         */
        FIRMA_ILLEGGIBILE((client, registrato) ->
            registrato.clona().conFirma("non è una firma".getBytes(StandardCharsets.UTF_8))),
        SENZA_VERIFICA_UTENTE((client, registrato) -> registrato.clona().senzaVerificaUtente()),
        /**
         * Pagina di phishing che inoltra la sfida di PICUS.
         */
        ORIGINE_DIVERSA((client, registrato) -> registrato.clona().perOrigine("https://picus-falso.example")),
        /**
         * Pagina di un altro sito che incorpora PICUS in un frame.
         */
        FRAME_DI_ALTRA_ORIGINE((client, registrato) -> registrato.clona().daFrameDiAltraOrigine()),
        DOMINIO_DIVERSO((client, registrato) -> registrato.clona().perDominio("picus-falso.example")),
        /**
         * Credenziale vera presentata con lo user handle di un altro account.
         */
        USER_HANDLE_ALTRUI((client, registrato) -> {
            try {
                AutenticatoreVirtuale altro = client.nuovoAutenticatore();
                client.registra(client.accediConPassword(client.nuovoAccount("BANCO")), altro, "Altro");
                return registrato.clona().conUserHandle(altro.userHandle());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        final BiFunction<ClientPasskey, AutenticatoreVirtuale, AutenticatoreVirtuale> dispositivo;

        AccessoNonValido(BiFunction<ClientPasskey, AutenticatoreVirtuale, AutenticatoreVirtuale> dispositivo) {
            this.dispositivo = dispositivo;
        }
    }

    @ParameterizedTest(name = "CA-3 · {0}: 401 generico, nessuna sessione, passkey registrata intatta")
    @EnumSource(AccessoNonValido.class)
    void accessoNonValido(AccessoNonValido caso) throws Exception {
        AutenticatoreVirtuale registrato = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(client.nuovoAccount("OPT")), registrato, "Telefono");
        String usoPrima = client.usoSalvato(registrato);

        assertAccessoNegato(client.accediConPasskey(caso.dispositivo.apply(client, registrato)));

        assertEquals(usoPrima, client.usoSalvato(registrato), "contatore e ultimo uso invariati");
        assertEquals(204, client.accediConPasskey(registrato).getResponse().getStatus(),
            "la passkey vera continua a funzionare");
    }

    @Test
    @DisplayName("CA-3 · la sfida è monouso: senza opzioni, ripetuta o firmata per un'altra sessione l'accesso è negato")
    void sfidaMonouso() throws Exception {
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(client.nuovoAccount("OPT")), dispositivo, "Telefono");

        // Firmata per la sfida di un'altra sessione.
        MockHttpSession altra = new MockHttpSession();
        String rispostaAltrui = dispositivo.firma(client.opzioniAccessoValide(altra));
        MockHttpSession questa = new MockHttpSession();
        client.opzioniAccessoValide(questa);
        assertAccessoNegato(client.accedi(questa, rispostaAltrui));

        // Senza opzioni nella sessione.
        assertAccessoNegato(client.accedi(new MockHttpSession(), rispostaAltrui));

        // Riuscita una volta, la stessa risposta non vale più, nemmeno nella sessione che l'aveva chiesta.
        MockHttpSession buona = new MockHttpSession();
        String risposta = dispositivo.firma(client.opzioniAccessoValide(buona));
        assertEquals(204, client.accedi(buona, risposta).getResponse().getStatus());
        assertAccessoNegato(client.accedi(buona, risposta));
    }

    @Test
    @DisplayName("CA-3 · un tentativo respinto consuma la sfida: la risposta corretta alla stessa sfida è negata")
    void tentativoRespintoConsumaLaSfida() throws Exception {
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(client.nuovoAccount("OPT")), dispositivo, "Telefono");
        MockHttpSession sessione = new MockHttpSession();
        String opzioni = client.opzioniAccessoValide(sessione);

        assertAccessoNegato(client.accedi(sessione, dispositivo.clona().conFirmaAlterata().firma(opzioni)));
        assertAccessoNegato(client.accedi(sessione, dispositivo.firma(opzioni)));
    }

    @Test
    @DisplayName("CA-3 · una copia della passkey rimasta indietro col contatore è respinta, l'originale no")
    void passkeyClonata() throws Exception {
        AutenticatoreVirtuale originale = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(client.nuovoAccount("OPERATORE")), originale, "Chiave");
        AutenticatoreVirtuale copia = originale.clona();
        assertEquals(204, client.accediConPasskey(originale).getResponse().getStatus());
        assertEquals(204, client.accediConPasskey(originale).getResponse().getStatus());

        assertAccessoNegato(client.accediConPasskey(copia));

        assertTrue(client.usoSalvato(originale).startsWith("2|"), "il contatore non arretra");
        assertEquals(204, client.accediConPasskey(originale).getResponse().getStatus());
    }

    /*
    Richieste di accesso non valide, divise in tre classi con esito e corpo esatti:
    1. corpo che non è un oggetto JSON: errore di formato comune a tutte le API (400, campi vuoti);
    2. oggetto JSON senza l'oggetto credenziale: errore di formato del controller (400 su campi.credenziale).
       DIFFORME dal contratto della PR #349, che promette 401 generico «per qualsiasi errore» dell'accesso: non
       rivela nulla sull'account, perché arriva prima di ogni verifica, ma l'esito va concordato con il backend.
       Il test fissa il comportamento attuale: se il backend passa al 401, va aggiornato insieme;
    3. oggetto credenziale presente ma non valido: errore di autenticazione, 401 generico come ogni altra passkey
       respinta.
    In tutti i casi la sessione resta anonima.
    */

    @ParameterizedTest(name = "CA-3 · formato · corpo non JSON o non oggetto [{0}]: 400 di formato, nessuna sessione")
    @ValueSource(strings = {"", "{", "[]", "null", "\"testo\""})
    void corpoNonLeggibile(String corpo) throws Exception {
        MvcResult esito = accessoConCorpo(corpo);

        assertEquals(400, esito.getResponse().getStatus());
        assertErrore(esito, "BAD_REQUEST", MESSAGGIO_FORMATO_NON_VALIDO, Map.of());
        assertFalse(autenticata(sessione(esito)));
    }

    @ParameterizedTest(name = "CA-3 · formato · difforme dalla #349 · senza oggetto credenziale [{0}]: 400 su campi.credenziale")
    @ValueSource(strings = {"{}", "{\"altro\":{}}", "{\"credenziale\":null}", "{\"credenziale\":\"testo\"}",
        "{\"credenziale\":[]}", "{\"credenziale\":42}"})
    void credenzialeNonOggetto(String corpo) throws Exception {
        MvcResult esito = accessoConCorpo(corpo);

        assertEquals(400, esito.getResponse().getStatus(), "esito attuale; il contratto della #349 indica 401");
        assertErrore(esito, "BAD_REQUEST", MESSAGGIO_FORMATO_NON_VALIDO,
            Map.of("credenziale", MESSAGGIO_CREDENZIALE_NON_OGGETTO));
        assertFalse(autenticata(sessione(esito)));
    }

    @ParameterizedTest(name = "CA-3 · autenticazione · credenziale non valida [{0}]: 401 generico, nessuna sessione")
    @ValueSource(strings = {
        "{\"credenziale\":{}}",
        "{\"credenziale\":{\"id\":\"x\",\"type\":\"public-key\",\"response\":{}}}",
        "{\"credenziale\":{\"id\":\"AAAA\",\"rawId\":\"AAAA\",\"type\":\"public-key\",\"response\":"
            + "{\"clientDataJSON\":\"!!\",\"authenticatorData\":\"!!\",\"signature\":\"!!\"},\"clientExtensionResults\":{}}}",
        "{\"credenziale\":{\"id\":\"AAAA\",\"rawId\":\"AAAA\",\"type\":\"password\",\"response\":"
            + "{\"clientDataJSON\":\"e30\",\"authenticatorData\":\"AAAA\",\"signature\":\"AAAA\"},\"clientExtensionResults\":{}}}"})
    void credenzialeNonValida(String corpo) throws Exception {
        assertAccessoNegato(accessoConCorpo(corpo));
    }

    @Test
    @DisplayName("CA-3 · formato · corpo oltre 32 KB: 413 prima della lettura, nessuna sessione")
    void corpoTroppoGrande() throws Exception {
        MvcResult esito = accessoConCorpo("{\"credenziale\":{\"id\":\"" + "a".repeat(40_000) + "\"}}");

        assertEquals(413, esito.getResponse().getStatus());
        assertErrore(esito, "PAYLOAD_TOO_LARGE", MESSAGGIO_TROPPO_GRANDE, Map.of());
        assertFalse(autenticata(sessione(esito)));
    }

    private MvcResult accessoConCorpo(String corpo) throws Exception {
        MockHttpSession sessione = new MockHttpSession();
        client.opzioniAccessoValide(sessione);
        return client.accedi(sessione, corpo);
    }

    // account revocato

    @Test
    @DisplayName("CA-3 · account revocato con la passkey ancora salvata: stesso 401 di una passkey sconosciuta, nessun uso registrato")
    void accountRevocato() throws Exception {
        Account account = client.nuovoAccount("OPT");
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(account), dispositivo, "Telefono");
        String usoPrima = client.usoSalvato(dispositivo);
        MvcResult sconosciuta = client.accediConPasskey(client.nuovoAutenticatore());

        client.revocaStato(account);
        MvcResult revocato = client.accediConPasskey(dispositivo);

        assertAccessoNegato(revocato);
        assertEquals(sconosciuta.getResponse().getContentAsString(), revocato.getResponse().getContentAsString(),
            "il messaggio non rivela lo stato dell'account");
        assertEquals(usoPrima, client.usoSalvato(dispositivo));
    }

    @Test
    @DisplayName("CA-3 · la revoca del Banco elimina le passkey e chiude la sessione aperta con la passkey")
    void revocaDelBanco() throws Exception {
        Account opt = client.nuovoAccount("OPT");
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(opt), dispositivo, "Telefono");
        MockHttpSession conPasskey = client.sessioneConPasskey(dispositivo);
        assertEquals(200, client.statoDi("/api/richieste/mie", conPasskey));
        MockHttpSession banco = client.accediConPassword(client.nuovoAccount("BANCO"));

        assertEquals(200, mvc.perform(post("/api/opt/" + opt.id() + "/revoca").session(banco).with(csrf()))
            .andReturn().getResponse().getStatus());

        assertEquals(0, client.passkeyDi(opt));
        assertEquals(401, client.statoDi("/api/richieste/mie", conPasskey));
        assertAccessoNegato(client.accediConPasskey(dispositivo));
    }

    // ritorno a email e password

    @Test
    @DisplayName("CA-4 · cerimonia annullata o passkey indisponibile: nella stessa sessione si accede con email e password")
    void annullataPoiPassword() throws Exception {
        Account account = client.nuovoAccount("OPT");
        client.registra(client.accediConPassword(account), client.nuovoAutenticatore(), "Telefono");
        MockHttpSession sessione = new MockHttpSession();
        client.opzioniAccessoValide(sessione);
        // L'utente annulla sul dispositivo, o la passkey non è su questo dispositivo: il browser non chiama il server.

        MvcResult esito = client.loginConPassword(account.email(), PASSWORD, sessione);

        assertEquals(204, esito.getResponse().getStatus());
        assertEquals(200, client.statoDi("/opt/dashboard", sessione(esito)));
    }

    @Test
    @DisplayName("CA-4 · dopo una passkey respinta l'accesso con email e password riesce nella stessa sessione")
    void respintaPoiPassword() throws Exception {
        Account account = client.nuovoAccount("OPERATORE");
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(client.accediConPassword(account), dispositivo, "Telefono");
        MockHttpSession sessione = new MockHttpSession();
        MvcResult respinta = client.accedi(sessione, dispositivo.clona().conFirmaAlterata()
            .firma(client.opzioniAccessoValide(sessione)));
        assertAccessoNegato(respinta);

        MvcResult esito = client.loginConPassword(account.email(), PASSWORD, sessione(respinta));

        assertEquals(204, esito.getResponse().getStatus());
        assertEquals(200, client.statoDi("/operatore/dashboard", sessione(esito)));
    }

    @Test
    @DisplayName("CA-4 · con una passkey registrata restano il login con password e la richiesta di recupero")
    void passwordERecuperoRestano() throws Exception {
        Account account = client.nuovoAccount("BANCO");
        client.registra(client.accediConPassword(account), client.nuovoAutenticatore(), "Telefono");

        assertEquals(204, client.loginConPassword(account.email(), PASSWORD, null).getResponse().getStatus());
        MvcResult recupero = mvc.perform(post("/api/auth/recupera").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(ClientPasskey.json(Map.of("email", account.email()))))
            .andReturn();
        assertEquals(200, recupero.getResponse().getStatus());
        assertNotNull(JsonPath.read(recupero.getResponse().getContentAsString(), "$.messaggio"));
        assertEquals(1, client.passkeyDi(account), "la sola richiesta di recupero non tocca le passkey");
    }

    /*
    Decisione del PO nella #349: quando l'utente completa il recupero della password si eliminano tutte le passkey
    dell'account; per accedere di nuovo con una passkey ne serve una nuova. Il link si ottiene dal servizio con gli
    stessi due passi del recupero in secondo piano, senza passare dalla posta, come in CollaudoRecuperoPasswordTest.
    L'altra metà della decisione (il cambio password da una sessione aperta conserva le passkey) non ha ancora un
    endpoint da collaudare: oggi la password si cambia solo dal link di recupero.
    */
    @Test
    @DisplayName("CA-4 · decisione del PO: il recupero completato elimina tutte le passkey, che non aprono più sessioni; se ne registra una nuova")
    void recuperoCompletatoEliminaLePasskey() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession conPassword = client.accediConPassword(account);
        AutenticatoreVirtuale telefono = client.nuovoAutenticatore();
        AutenticatoreVirtuale portatile = client.nuovoAutenticatore();
        client.registra(conPassword, telefono, "Telefono");
        client.registra(conPassword, portatile, "Portatile");
        MockHttpSession conPasskey = client.sessioneConPasskey(telefono);
        RecuperoPasswordService.DatiInvioRecupero link = recupero.preparaLink(account.email()).orElseThrow();
        recupero.confermaConsegna(link.idLink());

        MvcResult conferma = mvc.perform(post("/api/auth/recupera/conferma").with(csrf())
                .with(richiesta -> {
                    richiesta.setRemoteAddr("203.0.113.18");
                    return richiesta;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(ClientPasskey.json(Map.of("token", link.tokenInChiaro(), "nuovaPassword", NUOVA_PASSWORD))))
            .andReturn();

        assertEquals(200, conferma.getResponse().getStatus());
        assertEquals(0, client.passkeyDi(account), "tutte le passkey dell'account eliminate");
        assertAccessoNegato(client.accediConPasskey(telefono));
        assertAccessoNegato(client.accediConPasskey(portatile));
        assertEquals(401, client.statoDi(ClientPasskey.ELENCO, conPasskey), "la sessione aperta con la passkey si chiude");
        assertEquals(401, client.loginConPassword(account.email(), PASSWORD, null).getResponse().getStatus(),
            "la vecchia password non vale più");
        MvcResult nuovoLogin = client.loginConPassword(account.email(), NUOVA_PASSWORD, null);
        assertEquals(204, nuovoLogin.getResponse().getStatus());
        MockHttpSession dopoRecupero = sessione(nuovoLogin);
        assertEquals("[]", client.elenco(dopoRecupero).getResponse().getContentAsString());

        // Con la nuova password si registra una passkey nuova, che funziona.
        AutenticatoreVirtuale nuova = client.nuovoAutenticatore();
        MvcResult registrazione = client.confermaRegistrazione(dopoRecupero,
            nuova.crea(opzioniConPassword(dopoRecupero, NUOVA_PASSWORD)));
        assertEquals(201, registrazione.getResponse().getStatus());
        assertEquals(204, client.accediConPasskey(nuova).getResponse().getStatus());
    }

    private String opzioniConPassword(MockHttpSession sessione, String password) throws Exception {
        MvcResult esito = client.opzioniRegistrazione(sessione, password, "Dopo il recupero");
        assertEquals(200, esito.getResponse().getStatus());
        return esito.getResponse().getContentAsString();
    }

    // dati trattati

    @Test
    @DisplayName("CA-6 · chiave privata e risposte del dispositivo restano fuori da database, risposte HTTP e log")
    void soloLaPartePubblica(CapturedOutput log) throws Exception {
        // Solo i log di questo test: l'uscita catturata comprende anche quella dei test precedenti della classe, e
        // MockMvc stampa le richieste, password comprese, di ogni test che fallisce.
        int inizioLog = log.getAll().length();
        Account account = client.nuovoAccount("OPT");
        MockHttpSession sessione = client.accediConPassword(account);
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        List<String> segreti = new ArrayList<>(List.of(dispositivo.chiavePrivataCodificata(), PASSWORD));
        List<String> risposteDispositivo = new ArrayList<>();
        // Corpo di ogni risposta HTTP ricevuta dal browser durante le cerimonie.
        Map<String, String> corpiHttp = new LinkedHashMap<>();

        // Registrazione fallita, poi riuscita.
        String opzioniFallita = client.opzioniRegistrazione(sessione, "Telefono");
        corpiHttp.put("opzioni della registrazione fallita", opzioniFallita);
        String fallita = dispositivo.clona().senzaVerificaUtente().crea(opzioniFallita);
        MvcResult confermaFallita = client.confermaRegistrazione(sessione, fallita);
        assertErrore(confermaFallita, "BAD_REQUEST", MESSAGGIO_REGISTRAZIONE_NON_RIUSCITA, Map.of());
        corpiHttp.put("conferma fallita", confermaFallita.getResponse().getContentAsString());
        String opzioniRiuscita = client.opzioniRegistrazione(sessione, "Telefono");
        corpiHttp.put("opzioni della registrazione riuscita", opzioniRiuscita);
        String riuscita = dispositivo.crea(opzioniRiuscita);
        MvcResult conferma = client.confermaRegistrazione(sessione, riuscita);
        assertEquals(201, conferma.getResponse().getStatus());
        corpiHttp.put("conferma riuscita", conferma.getResponse().getContentAsString());
        // Accesso respinto, poi riuscito.
        MockHttpSession anonima = new MockHttpSession();
        String opzioniRespinta = client.opzioniAccessoValide(anonima);
        corpiHttp.put("opzioni dell'accesso respinto", opzioniRespinta);
        String respinta = dispositivo.clona().conFirmaAlterata().firma(opzioniRespinta);
        MvcResult accessoRespinto = client.accedi(anonima, respinta);
        assertAccessoNegato(accessoRespinto);
        corpiHttp.put("accesso respinto", accessoRespinto.getResponse().getContentAsString());
        MockHttpSession altra = new MockHttpSession();
        String opzioniAccettata = client.opzioniAccessoValide(altra);
        corpiHttp.put("opzioni dell'accesso riuscito", opzioniAccettata);
        String accettata = dispositivo.firma(opzioniAccettata);
        MvcResult accesso = client.accedi(altra, accettata);
        assertEquals(204, accesso.getResponse().getStatus());
        assertEquals("", accesso.getResponse().getContentAsString(), "l'accesso riuscito non ha corpo");
        MvcResult elencoHttp = client.elenco(sessione(accesso));
        assertEquals(200, elencoHttp.getResponse().getStatus());
        String elenco = elencoHttp.getResponse().getContentAsString();
        corpiHttp.put("elenco", elenco);
        for (String corpo : List.of(fallita, riuscita, respinta, accettata)) {
            Map<String, Object> risposta = JsonPath.read(corpo, "$.credenziale.response");
            for (String campo : List.of("clientDataJSON", "attestationObject", "authenticatorData", "signature")) {
                if (risposta.get(campo) instanceof String valore) {
                    risposteDispositivo.add(valore);
                }
            }
        }

        assertEquals(Set.of("id", "account_id", "credential_id", "chiave_pubblica", "contatore_firme", "etichetta",
                "creata_il", "ultimo_uso_il", "backup_idoneo", "backup_attivo"),
            Set.copyOf(jdbc.queryForList("select column_name from information_schema.columns "
                + "where table_name = 'utenze_passkey'", String.class)),
            "la tabella conserva solo i dati pubblici previsti");
        // Flag BE e BS dell'autenticatore (WebAuthn Level 3): metadati pubblici. Questo dispositivo non li alza.
        Map<String, Object> flagBackup = jdbc.queryForMap(
            "select backup_idoneo, backup_attivo from utenze_passkey where account_id = ?", account.id());
        assertEquals(Boolean.FALSE, flagBackup.get("backup_idoneo"));
        assertEquals(Boolean.FALSE, flagBackup.get("backup_attivo"));
        String riga = jdbc.queryForObject("select row_to_json(p)::text from utenze_passkey p where account_id = ?",
            String.class, account.id());
        String handle = jdbc.queryForObject("select user_handle from utenze_passkey_utente where account_id = ?",
            String.class, account.id());
        assertEquals(dispositivo.userHandle(), handle);
        assertFalse(handle.contains(account.email()) || handle.contains(account.id().toString()),
            "lo user handle non contiene dati dell'account");
        String testoLog = log.getAll().substring(inizioLog);
        for (String segreto : segreti) {
            assertFalse(riga.contains(segreto), "segreto nel database");
            assertFalse(testoLog.contains(segreto), "segreto nei log");
        }
        for (String valore : risposteDispositivo) {
            assertFalse(riga.contains(valore), "risposta del dispositivo salvata nel database");
            assertFalse(testoLog.contains(valore), "risposta del dispositivo nei log");
        }
        for (Map.Entry<String, String> corpoHttp : corpiHttp.entrySet()) {
            for (String segreto : segreti) {
                assertFalse(corpoHttp.getValue().contains(segreto), "segreto nella risposta: " + corpoHttp.getKey());
            }
            for (String valore : risposteDispositivo) {
                assertFalse(corpoHttp.getValue().contains(valore),
                    "risposta del dispositivo restituita al browser: " + corpoHttp.getKey());
            }
        }

        // Contratto completo delle risposte che descrivono la passkey: soli quattro campi pubblici.
        Set<String> campiPasskey = Set.of("id", "etichetta", "creataIl", "ultimoUsoIl");
        Map<String, Object> registrata = JsonPath.read(conferma.getResponse().getContentAsString(), "$");
        assertEquals(campiPasskey, registrata.keySet(), "campi della conferma");
        List<Map<String, Object>> voci = JsonPath.read(elenco, "$");
        assertEquals(1, voci.size());
        assertEquals(campiPasskey, voci.get(0).keySet(), "campi di ogni voce dell'elenco");
        assertEquals(registrata.get("id"), voci.get(0).get("id"));
        assertFalse(elenco.contains(dispositivo.credentialId()) || elenco.contains(dispositivo.chiavePubblicaCose())
                || elenco.contains(dispositivo.userHandle()),
            "l'elenco non espone i dati della credenziale");
    }
}
