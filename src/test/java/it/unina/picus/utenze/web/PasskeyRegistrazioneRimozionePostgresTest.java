package it.unina.picus.utenze.web;

import it.unina.picus.shared.IntegrazionePostgresql;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_NOME_MANCANTE;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_NON_TROVATA;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_PASSWORD_ERRATA;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_REGISTRAZIONE_NON_RIUSCITA;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_SFIDA_NON_VALIDA;
import static it.unina.picus.utenze.web.ClientPasskey.PASSWORD;
import static it.unina.picus.utenze.web.ClientPasskey.assertAccessoNegato;
import static it.unina.picus.utenze.web.ClientPasskey.assertErrore;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.utenze.web.ClientPasskey.Account;

/*
Collaudo delle passkey (#318, User Story #259), parte 1: registrazione, annullamento e rimozione, con la catena di
Spring Security reale, PostgreSQL reale e la libreria WebAuthn del server. Il dispositivo è AutenticatoreVirtuale:
crea credenziali ES256 vere e firma le sfide, quindi nessuna verifica del server viene aggirata.

Criteri della #259 coperti qui:
- CA-1 registrazione con password appena verificata, passkey mostrata tra quelle registrate; un tentativo annullato o
  fallito non aggiunge credenziali;
- CA-5 rimozione con conferma dell'identità: la passkey tolta non apre più sessioni, anche da una sessione aperta
  con email e password (passkey di cui si è perso l'accesso).
Accesso per ruolo, credenziali non valide, revoca, fallback e dati trattati: PasskeyAccessoPostgresTest.

Tecniche: classi di equivalenza sui ruoli e sulle cause di fallimento della cerimonia, test negativi con un controllo
positivo accanto a ogni diniego, transizioni della sfida (emessa, consumata, sostituita) e verifica dello stato nel
database dopo ogni tentativo. Esiti e messaggi attesi vengono dal contratto della PR #349 e sono scritti qui come
valori, non letti dal codice di produzione.
*/
@DisplayName("Passkey: registrazione, annullamento e rimozione su PostgreSQL (#318)")
@IntegrazionePostgresql
class PasskeyRegistrazioneRimozionePostgresTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private LimitatoreAccessi limitatore;
    @Value("${picus.app.base-url}")
    private String origine;

    private ClientPasskey client;

    @BeforeEach
    void prepara() {
        limitatore.azzeraTutto();
        client = new ClientPasskey(mvc, jdbc, encoder.encode(PASSWORD), origine);
    }

    // registrazione

    @ParameterizedTest(name = "CA-1 · {0}: con la password verificata registra la passkey e la mostra nell'elenco")
    @ValueSource(strings = {"BANCO", "OPT", "OPERATORE"})
    void registrazioneConPasswordVerificata(String ruolo) throws Exception {
        Account account = client.nuovoAccount(ruolo);
        MockHttpSession sessione = client.accediConPassword(account);
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();

        String opzioni = client.opzioniRegistrazione(sessione, "Telefono di prova");

        assertEquals("localhost", JsonPath.read(opzioni, "$.publicKey.rp.id"), "rp-id dall'indirizzo dell'app");
        assertEquals(account.email(), JsonPath.read(opzioni, "$.publicKey.user.name"));
        assertEquals("required", JsonPath.read(opzioni, "$.publicKey.authenticatorSelection.userVerification"),
            "il dispositivo deve verificare l'utente");
        assertEquals("required", JsonPath.read(opzioni, "$.publicKey.authenticatorSelection.residentKey"),
            "la passkey deve essere rilevabile, per l'accesso senza email");
        assertFalse(((String) JsonPath.read(opzioni, "$.publicKey.challenge")).isBlank());
        assertFalse(opzioni.contains(PASSWORD), "la password non torna mai al browser");

        MvcResult conferma = client.confermaRegistrazione(sessione, dispositivo.crea(opzioni));

        assertEquals(201, conferma.getResponse().getStatus());
        String corpo = conferma.getResponse().getContentAsString();
        Map<String, Object> registrata = JsonPath.read(corpo, "$");
        assertEquals(Set.of("id", "etichetta", "creataIl", "ultimoUsoIl"), registrata.keySet(),
            "nessun dato della credenziale nella risposta");
        assertEquals("Telefono di prova", registrata.get("etichetta"));
        assertNull(registrata.get("ultimoUsoIl"), "mai usata");

        MvcResult elenco = client.elenco(sessione);
        assertEquals(200, elenco.getResponse().getStatus());
        List<String> ids = JsonPath.read(elenco.getResponse().getContentAsString(), "$[*].id");
        assertEquals(List.of(registrata.get("id")), ids, "la passkey compare tra quelle registrate");

        Map<String, Object> riga = jdbc.queryForMap(
            "select credential_id, chiave_pubblica, contatore_firme from utenze_passkey where account_id = ?",
            account.id());
        assertEquals(dispositivo.credentialId(), riga.get("credential_id"));
        assertEquals(dispositivo.chiavePubblicaCose(), riga.get("chiave_pubblica"),
            "si salva la chiave pubblica creata dal dispositivo");
        assertEquals(0L, ((Number) riga.get("contatore_firme")).longValue());
    }

    @ParameterizedTest(name = "CA-1 · nome \"{0}\": 400 sul campo etichetta, prima di controllare la password")
    @ValueSource(strings = {"", "   "})
    @NullSource
    void nomeObbligatorio(String etichetta) throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession sessione = client.accediConPassword(account);

        MvcResult esito = client.opzioniRegistrazione(sessione, "Password-sbagliata-1", etichetta);

        assertEquals(400, esito.getResponse().getStatus());
        assertErrore(esito, "BAD_REQUEST", MESSAGGIO_NOME_MANCANTE, Map.of("etichetta", MESSAGGIO_NOME_MANCANTE));
        assertEquals(0, client.passkeyDi(account));
    }

    @Test
    @DisplayName("Il titolare rinomina una sua passkey senza password; quella di un altro account sembra inesistente")
    void rinomina() throws Exception {
        MockHttpSession sessione = client.accediConPassword(client.nuovoAccount("OPERATORE"));
        String id = client.registra(sessione, client.nuovoAutenticatore(), "Telefono");
        MockHttpSession altra = client.accediConPassword(client.nuovoAccount("OPT"));

        MvcResult rinominata = client.rinomina(sessione, id, "  Telefono di lavoro ");
        assertEquals(200, rinominata.getResponse().getStatus());
        assertEquals("Telefono di lavoro", JsonPath.read(rinominata.getResponse().getContentAsString(), "$.etichetta"));

        MvcResult vuoto = client.rinomina(sessione, id, " ");
        assertErrore(vuoto, "BAD_REQUEST", MESSAGGIO_NOME_MANCANTE, Map.of("etichetta", MESSAGGIO_NOME_MANCANTE));
        MvcResult altrui = client.rinomina(altra, id, "Preso");
        assertEquals(404, altrui.getResponse().getStatus());
        assertErrore(altrui, "NOT_FOUND", MESSAGGIO_NON_TROVATA, Map.of());

        assertEquals(List.of("Telefono di lavoro"),
            JsonPath.read(client.elenco(sessione).getResponse().getContentAsString(), "$[*].etichetta"));
    }

    @Test
    @DisplayName("CA-1 · password errata o vuota: 400 sul campo password, nessuna sfida e nessuna credenziale")
    void passwordErrataNonAvviaLaRegistrazione() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession sessione = client.accediConPassword(account);

        for (String password : new String[] {"Password-sbagliata-1", ""}) {
            MvcResult esito = client.opzioniRegistrazione(sessione, password, "Telefono");
            assertEquals(400, esito.getResponse().getStatus());
            assertErrore(esito, "BAD_REQUEST", MESSAGGIO_PASSWORD_ERRATA, Map.of("password", MESSAGGIO_PASSWORD_ERRATA));
        }

        // Una risposta valida per la sfida di un'altra sessione non trova alcuna sfida in questa.
        MockHttpSession altra = client.accediConPassword(client.nuovoAccount("OPT"));
        String rispostaAltrui = client.nuovoAutenticatore().crea(client.opzioniRegistrazione(altra, "Telefono"));
        MvcResult conferma = client.confermaRegistrazione(sessione, rispostaAltrui);

        assertEquals(400, conferma.getResponse().getStatus());
        assertErrore(conferma, "BAD_REQUEST", MESSAGGIO_SFIDA_NON_VALIDA, Map.of());
        assertEquals(0, client.passkeyDi(account));
    }

    @Test
    @DisplayName("Senza sessione elenco, registrazione e rimozione rispondono 401 senza dati")
    void gestioneRiservataAgliAutenticati() throws Exception {
        MockHttpSession anonima = new MockHttpSession();
        String passkeyId = UUID.randomUUID().toString();

        List<MockHttpServletResponse> risposte = List.of(
            client.elenco(anonima).getResponse(),
            client.opzioniRegistrazione(anonima, PASSWORD, null).getResponse(),
            client.confermaRegistrazione(anonima, "{\"credenziale\":{}}").getResponse(),
            client.rimuovi(anonima, passkeyId, PASSWORD).getResponse());

        for (MockHttpServletResponse risposta : risposte) {
            assertEquals(401, risposta.getStatus());
            assertEquals("", risposta.getContentAsString());
        }
    }

    // annullamento e fallimento

    @Test
    @DisplayName("CA-1 · cerimonia annullata sul dispositivo: nessuna credenziale; una nuova registrazione riesce")
    void registrazioneAnnullata() throws Exception {
        Account account = client.nuovoAccount("OPERATORE");
        MockHttpSession sessione = client.accediConPassword(account);

        client.opzioniRegistrazione(sessione, "Telefono");
        // L'utente annulla la verifica sul dispositivo: il browser non chiama più il server.

        assertEquals("[]", client.elenco(sessione).getResponse().getContentAsString());
        assertEquals(0, client.passkeyDi(account));

        client.registra(sessione, client.nuovoAutenticatore(), "Secondo tentativo");
        assertEquals(1, client.passkeyDi(account));
    }

    /** Cause di fallimento della registrazione, una per verifica della libreria WebAuthn. */
    enum RegistrazioneFallita {
        SENZA_VERIFICA_UTENTE(AutenticatoreVirtuale::senzaVerificaUtente),
        ORIGINE_DIVERSA(a -> a.perOrigine("https://picus-falso.example")),
        FRAME_DI_ALTRA_ORIGINE(AutenticatoreVirtuale::daFrameDiAltraOrigine),
        DOMINIO_DIVERSO(a -> a.perDominio("picus-falso.example")),
        SENZA_DATI_DELLA_CREDENZIALE(AutenticatoreVirtuale::senzaDatiCredenziale);

        final UnaryOperator<AutenticatoreVirtuale> dispositivo;

        RegistrazioneFallita(UnaryOperator<AutenticatoreVirtuale> dispositivo) {
            this.dispositivo = dispositivo;
        }
    }

    @ParameterizedTest(name = "CA-1 · {0}: 400, nessuna credenziale e la sfida non si riusa")
    @EnumSource(RegistrazioneFallita.class)
    void registrazioneFallita(RegistrazioneFallita causa) throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession sessione = client.accediConPassword(account);
        String opzioni = client.opzioniRegistrazione(sessione, "Telefono");

        MvcResult esito = client.confermaRegistrazione(sessione, causa.dispositivo.apply(client.nuovoAutenticatore()).crea(opzioni));

        assertEquals(400, esito.getResponse().getStatus());
        assertErrore(esito, "BAD_REQUEST", MESSAGGIO_REGISTRAZIONE_NON_RIUSCITA, Map.of());
        assertEquals(0, client.passkeyDi(account));
        // La sfida è monouso anche se la verifica fallisce: una risposta corretta alla stessa sfida è respinta.
        MvcResult ripresa = client.confermaRegistrazione(sessione, client.nuovoAutenticatore().crea(opzioni));
        assertErrore(ripresa, "BAD_REQUEST", MESSAGGIO_SFIDA_NON_VALIDA, Map.of());
        assertEquals(0, client.passkeyDi(account));
    }

    @Test
    @DisplayName("CA-1 · risposta a una sfida superata da una nuova richiesta: 400 e nessuna credenziale")
    void rispostaAUnaSfidaPrecedente() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession sessione = client.accediConPassword(account);
        String prima = client.opzioniRegistrazione(sessione, "Primo");
        String seconda = client.opzioniRegistrazione(sessione, "Secondo");
        assertFalse(JsonPath.read(prima, "$.publicKey.challenge").equals(JsonPath.read(seconda, "$.publicKey.challenge")));

        MvcResult esito = client.confermaRegistrazione(sessione, client.nuovoAutenticatore().crea(prima));

        assertErrore(esito, "BAD_REQUEST", MESSAGGIO_REGISTRAZIONE_NON_RIUSCITA, Map.of());
        assertEquals(0, client.passkeyDi(account));
    }

    @Test
    @DisplayName("CA-1 · conferma ripetuta: la seconda è respinta e la passkey resta una")
    void confermaRipetuta() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession sessione = client.accediConPassword(account);
        String risposta = client.nuovoAutenticatore().crea(client.opzioniRegistrazione(sessione, "Telefono"));
        assertEquals(201, client.confermaRegistrazione(sessione, risposta).getResponse().getStatus());

        MvcResult ripetuta = client.confermaRegistrazione(sessione, risposta);

        assertErrore(ripetuta, "BAD_REQUEST", MESSAGGIO_SFIDA_NON_VALIDA, Map.of());
        assertEquals(1, client.passkeyDi(account));
    }

    @Test
    @DisplayName("CA-1 · la stessa passkey non si registra due volte: esclusa nelle opzioni, respinta se forzata")
    void credenzialeGiaRegistrata() throws Exception {
        Account account = client.nuovoAccount("BANCO");
        MockHttpSession sessione = client.accediConPassword(account);
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        client.registra(sessione, dispositivo, "Telefono");

        String opzioni = client.opzioniRegistrazione(sessione, "Di nuovo");
        List<String> escluse = JsonPath.read(opzioni, "$.publicKey.excludeCredentials[*].id");
        assertEquals(List.of(dispositivo.credentialId()), escluse,
            "il browser deve sapere che questa passkey c'è già");

        MvcResult forzata = client.confermaRegistrazione(sessione, dispositivo.crea(opzioni));

        assertEquals(400, forzata.getResponse().getStatus());
        assertEquals(1, client.passkeyDi(account));
    }

    // rimozione

    @Test
    @DisplayName("CA-5 · da una sessione con password si rimuove la passkey persa: non apre più sessioni, le altre sessioni si chiudono")
    void rimozioneDiUnaPasskeyPersa() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession conPassword = client.accediConPassword(account);
        AutenticatoreVirtuale persa = client.nuovoAutenticatore();
        AutenticatoreVirtuale portatile = client.nuovoAutenticatore();
        String idPersa = client.registra(conPassword, persa, "Telefono smarrito");
        client.registra(conPassword, portatile, "Portatile");
        MockHttpSession apertaConLaPersa = client.sessioneConPasskey(persa);
        MockHttpSession apertaColPortatile = client.sessioneConPasskey(portatile);

        MvcResult esito = client.rimuovi(conPassword, idPersa, PASSWORD);

        assertEquals(204, esito.getResponse().getStatus());
        assertAccessoNegato(client.accediConPasskey(persa));
        assertEquals(List.of("Portatile"),
            JsonPath.read(client.elenco(conPassword).getResponse().getContentAsString(), "$[*].etichetta"),
            "la sessione di chi ha rimosso resta aperta");
        assertEquals(401, client.statoDi(ClientPasskey.ELENCO, apertaConLaPersa), "sessione della passkey tolta chiusa");
        assertEquals(401, client.statoDi(ClientPasskey.ELENCO, apertaColPortatile), "anche le altre sessioni si chiudono");
        assertEquals(204, client.accediConPasskey(portatile).getResponse().getStatus(), "l'altra passkey funziona ancora");
    }

    @Test
    @DisplayName("CA-5 · rimozione dalla sessione aperta con la stessa passkey: la sessione resta, la passkey non apre più")
    void rimozioneDallaSessioneDellaStessaPasskey() throws Exception {
        Account account = client.nuovoAccount("OPERATORE");
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        String id = client.registra(client.accediConPassword(account), dispositivo, "Telefono");
        MockHttpSession conPasskey = client.sessioneConPasskey(dispositivo);

        assertEquals(204, client.rimuovi(conPasskey, id, PASSWORD).getResponse().getStatus());

        assertEquals(200, client.statoDi(ClientPasskey.ELENCO, conPasskey));
        assertEquals(200, client.statoDi("/operatore/dashboard", conPasskey));
        assertAccessoNegato(client.accediConPasskey(dispositivo));
        assertEquals(0, client.passkeyDi(account));
    }

    @Test
    @DisplayName("CA-5 · password di conferma errata: 400 sul campo password, la passkey resta valida e le sessioni aperte")
    void rimozioneConPasswordErrata() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession conPassword = client.accediConPassword(account);
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        String id = client.registra(conPassword, dispositivo, "Telefono");
        MockHttpSession altra = client.sessioneConPasskey(dispositivo);

        MvcResult esito = client.rimuovi(conPassword, id, "Password-sbagliata-1");

        assertEquals(400, esito.getResponse().getStatus());
        assertErrore(esito, "BAD_REQUEST", MESSAGGIO_PASSWORD_ERRATA, Map.of("password", MESSAGGIO_PASSWORD_ERRATA));
        assertEquals(1, client.passkeyDi(account));
        assertEquals(200, client.statoDi(ClientPasskey.ELENCO, altra), "nessuna sessione chiusa");
        assertEquals(204, client.accediConPasskey(dispositivo).getResponse().getStatus());
    }

    @Test
    @DisplayName("CA-5 · la passkey di un altro account non si rimuove: 404 come una passkey inesistente")
    void passkeyAltruiOInesistente() throws Exception {
        Account titolare = client.nuovoAccount("OPT");
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        String id = client.registra(client.accediConPassword(titolare), dispositivo, "Telefono");
        MockHttpSession titolareConPasskey = client.sessioneConPasskey(dispositivo);
        MockHttpSession estranea = client.accediConPassword(client.nuovoAccount("OPT"));

        MvcResult altrui = client.rimuovi(estranea, id, PASSWORD);
        MvcResult inesistente = client.rimuovi(estranea, UUID.randomUUID().toString(), PASSWORD);

        for (MvcResult esito : List.of(altrui, inesistente)) {
            assertEquals(404, esito.getResponse().getStatus());
            assertErrore(esito, "NOT_FOUND", MESSAGGIO_NON_TROVATA, Map.of());
        }
        assertEquals(1, client.passkeyDi(titolare));
        assertEquals(200, client.statoDi(ClientPasskey.ELENCO, titolareConPasskey), "le sessioni del titolare restano");
        assertEquals(204, client.accediConPasskey(dispositivo).getResponse().getStatus());
    }

    @Test
    @DisplayName("Ogni account vede soltanto le proprie passkey")
    void elencoSoloProprio() throws Exception {
        MockHttpSession prima = client.accediConPassword(client.nuovoAccount("OPT"));
        MockHttpSession seconda = client.accediConPassword(client.nuovoAccount("OPT"));
        String id = client.registra(prima, client.nuovoAutenticatore(), "Della prima");

        assertEquals("[]", client.elenco(seconda).getResponse().getContentAsString());
        assertTrue(client.elenco(prima).getResponse().getContentAsString().contains(id));
    }

    @Test
    @DisplayName("Senza token CSRF registrazione e rimozione sono respinte e non cambiano nulla")
    void senzaCsrf() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession sessione = client.accediConPassword(account);
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        String id = client.registra(sessione, dispositivo, "Telefono");

        int opzioni = mvc.perform(post(ClientPasskey.OPZIONI_REGISTRAZIONE).session(sessione)
                .contentType(MediaType.APPLICATION_JSON).content(ClientPasskey.json(Map.of("password", PASSWORD))))
            .andReturn().getResponse().getStatus();
        int rimozione = mvc.perform(post(ClientPasskey.RIMOZIONE, id).session(sessione)
                .contentType(MediaType.APPLICATION_JSON).content(ClientPasskey.json(Map.of("password", PASSWORD))))
            .andReturn().getResponse().getStatus();

        assertEquals(403, opzioni);
        assertEquals(403, rimozione);
        assertEquals(1, client.passkeyDi(account));
        assertEquals(200, mvc.perform(get(ClientPasskey.ELENCO).session(sessione).with(csrf()))
            .andReturn().getResponse().getStatus(), "la sessione resta valida");
    }
}
