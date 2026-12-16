package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import it.unina.picus.shared.IntegrazionePostgresql;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_NOME_MANCANTE;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_NON_TROVATA;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_PASSWORD_ERRATA;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_REGISTRAZIONE_NON_RIUSCITA;
import static it.unina.picus.utenze.web.ClientPasskey.MESSAGGIO_SFIDA_NON_VALIDA;
import static it.unina.picus.utenze.web.ClientPasskey.PASSWORD;
import static it.unina.picus.utenze.web.ClientPasskey.assertAccessoNegato;
import static it.unina.picus.utenze.web.ClientPasskey.assertErrore;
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
import org.junit.jupiter.api.Tag;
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
@Tag("task-318")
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

        assertThat(JsonPath.<Object>read(opzioni, "$.publicKey.rp.id")).as("rp-id dall'indirizzo dell'app").isEqualTo("localhost");
        assertThat(JsonPath.<Object>read(opzioni, "$.publicKey.user.name")).isEqualTo(account.email());
        assertThat(JsonPath.<Object>read(opzioni, "$.publicKey.authenticatorSelection.userVerification"))
                .as("il dispositivo deve verificare l'utente")
                .isEqualTo("required");
        assertThat(JsonPath.<Object>read(opzioni, "$.publicKey.authenticatorSelection.residentKey"))
                .as("la passkey deve essere rilevabile, per l'accesso senza email")
                .isEqualTo("required");
        assertThat(((String) JsonPath.read(opzioni, "$.publicKey.challenge"))).isNotBlank();
        assertThat(opzioni).as("la password non torna mai al browser").doesNotContain(PASSWORD);

        MvcResult conferma = client.confermaRegistrazione(sessione, dispositivo.crea(opzioni));

        assertThat(conferma.getResponse().getStatus()).isEqualTo(201);
        String corpo = conferma.getResponse().getContentAsString();
        Map<String, Object> registrata = JsonPath.read(corpo, "$");
        assertThat(registrata.keySet())
                .as("nessun dato della credenziale nella risposta")
                .isEqualTo(Set.of("id", "etichetta", "creataIl", "ultimoUsoIl"));
        assertThat(registrata.get("etichetta")).isEqualTo("Telefono di prova");
        assertThat(registrata.get("ultimoUsoIl")).as("mai usata").isNull();

        MvcResult elenco = client.elenco(sessione);
        assertThat(elenco.getResponse().getStatus()).isEqualTo(200);
        List<String> ids = JsonPath.read(elenco.getResponse().getContentAsString(), "$[*].id");
        assertThat(ids).as("la passkey compare tra quelle registrate").isEqualTo(List.of(registrata.get("id")));

        Map<String, Object> riga = jdbc.queryForMap(
            "select credential_id, chiave_pubblica, contatore_firme from utenze_passkey where account_id = ?",
            account.id());
        assertThat(riga.get("credential_id")).isEqualTo(dispositivo.credentialId());
        assertThat(riga.get("chiave_pubblica"))
                .as("si salva la chiave pubblica creata dal dispositivo")
                .isEqualTo(dispositivo.chiavePubblicaCose());
        assertThat(((Number) riga.get("contatore_firme")).longValue()).isEqualTo(0L);
    }

    @ParameterizedTest(name = "CA-1 · nome \"{0}\": 400 sul campo etichetta, prima di controllare la password")
    @ValueSource(strings = {"", "   "})
    @NullSource
    void nomeObbligatorio(String etichetta) throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession sessione = client.accediConPassword(account);

        MvcResult esito = client.opzioniRegistrazione(sessione, "Password-sbagliata-1", etichetta);

        assertThat(esito.getResponse().getStatus()).isEqualTo(400);
        assertErrore(esito, "BAD_REQUEST", MESSAGGIO_NOME_MANCANTE, Map.of("etichetta", MESSAGGIO_NOME_MANCANTE));
        assertThat(client.passkeyDi(account)).isEqualTo(0);
    }

    @Test
    @DisplayName("Il titolare rinomina una sua passkey senza password; quella di un altro account sembra inesistente")
    void rinomina() throws Exception {
        MockHttpSession sessione = client.accediConPassword(client.nuovoAccount("OPERATORE"));
        String id = client.registra(sessione, client.nuovoAutenticatore(), "Telefono");
        MockHttpSession altra = client.accediConPassword(client.nuovoAccount("OPT"));

        MvcResult rinominata = client.rinomina(sessione, id, "  Telefono di lavoro ");
        assertThat(rinominata.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<Object>read(rinominata.getResponse().getContentAsString(), "$.etichetta")).isEqualTo("Telefono di lavoro");

        MvcResult vuoto = client.rinomina(sessione, id, " ");
        assertErrore(vuoto, "BAD_REQUEST", MESSAGGIO_NOME_MANCANTE, Map.of("etichetta", MESSAGGIO_NOME_MANCANTE));
        MvcResult altrui = client.rinomina(altra, id, "Preso");
        assertThat(altrui.getResponse().getStatus()).isEqualTo(404);
        assertErrore(altrui, "NOT_FOUND", MESSAGGIO_NON_TROVATA, Map.of());

        assertThat(JsonPath.<Object>read(client.elenco(sessione).getResponse().getContentAsString(), "$[*].etichetta"))
                .isEqualTo(List.of("Telefono di lavoro"));
    }

    @Test
    @DisplayName("CA-1 · password errata o vuota: 400 sul campo password, nessuna sfida e nessuna credenziale")
    void passwordErrataNonAvviaLaRegistrazione() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession sessione = client.accediConPassword(account);

        for (String password : new String[] {"Password-sbagliata-1", ""}) {
            MvcResult esito = client.opzioniRegistrazione(sessione, password, "Telefono");
            assertThat(esito.getResponse().getStatus()).isEqualTo(400);
            assertErrore(esito, "BAD_REQUEST", MESSAGGIO_PASSWORD_ERRATA, Map.of("password", MESSAGGIO_PASSWORD_ERRATA));
        }

        // Una risposta valida per la sfida di un'altra sessione non trova alcuna sfida in questa.
        MockHttpSession altra = client.accediConPassword(client.nuovoAccount("OPT"));
        String rispostaAltrui = client.nuovoAutenticatore().crea(client.opzioniRegistrazione(altra, "Telefono"));
        MvcResult conferma = client.confermaRegistrazione(sessione, rispostaAltrui);

        assertThat(conferma.getResponse().getStatus()).isEqualTo(400);
        assertErrore(conferma, "BAD_REQUEST", MESSAGGIO_SFIDA_NON_VALIDA, Map.of());
        assertThat(client.passkeyDi(account)).isEqualTo(0);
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
            assertThat(risposta.getStatus()).isEqualTo(401);
            assertThat(risposta.getContentAsString()).isEqualTo("");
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

        assertThat(client.elenco(sessione).getResponse().getContentAsString()).isEqualTo("[]");
        assertThat(client.passkeyDi(account)).isEqualTo(0);

        client.registra(sessione, client.nuovoAutenticatore(), "Secondo tentativo");
        assertThat(client.passkeyDi(account)).isEqualTo(1);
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

        assertThat(esito.getResponse().getStatus()).isEqualTo(400);
        assertErrore(esito, "BAD_REQUEST", MESSAGGIO_REGISTRAZIONE_NON_RIUSCITA, Map.of());
        assertThat(client.passkeyDi(account)).isEqualTo(0);
        // La sfida è monouso anche se la verifica fallisce: una risposta corretta alla stessa sfida è respinta.
        MvcResult ripresa = client.confermaRegistrazione(sessione, client.nuovoAutenticatore().crea(opzioni));
        assertErrore(ripresa, "BAD_REQUEST", MESSAGGIO_SFIDA_NON_VALIDA, Map.of());
        assertThat(client.passkeyDi(account)).isEqualTo(0);
    }

    @Test
    @DisplayName("CA-1 · risposta a una sfida superata da una nuova richiesta: 400 e nessuna credenziale")
    void rispostaAUnaSfidaPrecedente() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession sessione = client.accediConPassword(account);
        String prima = client.opzioniRegistrazione(sessione, "Primo");
        String seconda = client.opzioniRegistrazione(sessione, "Secondo");
        assertThat(JsonPath.<Object>read(prima, "$.publicKey.challenge")).isNotEqualTo(JsonPath.read(seconda, "$.publicKey.challenge"));

        MvcResult esito = client.confermaRegistrazione(sessione, client.nuovoAutenticatore().crea(prima));

        assertErrore(esito, "BAD_REQUEST", MESSAGGIO_REGISTRAZIONE_NON_RIUSCITA, Map.of());
        assertThat(client.passkeyDi(account)).isEqualTo(0);
    }

    @Test
    @DisplayName("CA-1 · conferma ripetuta: la seconda è respinta e la passkey resta una")
    void confermaRipetuta() throws Exception {
        Account account = client.nuovoAccount("OPT");
        MockHttpSession sessione = client.accediConPassword(account);
        String risposta = client.nuovoAutenticatore().crea(client.opzioniRegistrazione(sessione, "Telefono"));
        assertThat(client.confermaRegistrazione(sessione, risposta).getResponse().getStatus()).isEqualTo(201);

        MvcResult ripetuta = client.confermaRegistrazione(sessione, risposta);

        assertErrore(ripetuta, "BAD_REQUEST", MESSAGGIO_SFIDA_NON_VALIDA, Map.of());
        assertThat(client.passkeyDi(account)).isEqualTo(1);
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
        assertThat(escluse)
                .as("il browser deve sapere che questa passkey c'è già")
                .isEqualTo(List.of(dispositivo.credentialId()));

        MvcResult forzata = client.confermaRegistrazione(sessione, dispositivo.crea(opzioni));

        assertThat(forzata.getResponse().getStatus()).isEqualTo(400);
        assertThat(client.passkeyDi(account)).isEqualTo(1);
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

        assertThat(esito.getResponse().getStatus()).isEqualTo(204);
        assertAccessoNegato(client.accediConPasskey(persa));
        assertThat(JsonPath.<Object>read(client.elenco(conPassword).getResponse().getContentAsString(), "$[*].etichetta"))
                .as("la sessione di chi ha rimosso resta aperta")
                .isEqualTo(List.of("Portatile"));
        assertThat(client.statoDi(ClientPasskey.ELENCO, apertaConLaPersa))
                .as("sessione della passkey tolta chiusa")
                .isEqualTo(401);
        assertThat(client.statoDi(ClientPasskey.ELENCO, apertaColPortatile))
                .as("anche le altre sessioni si chiudono")
                .isEqualTo(401);
        assertThat(client.accediConPasskey(portatile).getResponse().getStatus())
                .as("l'altra passkey funziona ancora")
                .isEqualTo(204);
    }

    @Test
    @DisplayName("CA-5 · rimozione dalla sessione aperta con la stessa passkey: la sessione resta, la passkey non apre più")
    void rimozioneDallaSessioneDellaStessaPasskey() throws Exception {
        Account account = client.nuovoAccount("OPERATORE");
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        String id = client.registra(client.accediConPassword(account), dispositivo, "Telefono");
        MockHttpSession conPasskey = client.sessioneConPasskey(dispositivo);

        assertThat(client.rimuovi(conPasskey, id, PASSWORD).getResponse().getStatus()).isEqualTo(204);

        assertThat(client.statoDi(ClientPasskey.ELENCO, conPasskey)).isEqualTo(200);
        assertThat(client.statoDi("/operatore/dashboard", conPasskey)).isEqualTo(200);
        assertAccessoNegato(client.accediConPasskey(dispositivo));
        assertThat(client.passkeyDi(account)).isEqualTo(0);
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

        assertThat(esito.getResponse().getStatus()).isEqualTo(400);
        assertErrore(esito, "BAD_REQUEST", MESSAGGIO_PASSWORD_ERRATA, Map.of("password", MESSAGGIO_PASSWORD_ERRATA));
        assertThat(client.passkeyDi(account)).isEqualTo(1);
        assertThat(client.statoDi(ClientPasskey.ELENCO, altra)).as("nessuna sessione chiusa").isEqualTo(200);
        assertThat(client.accediConPasskey(dispositivo).getResponse().getStatus()).isEqualTo(204);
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
            assertThat(esito.getResponse().getStatus()).isEqualTo(404);
            assertErrore(esito, "NOT_FOUND", MESSAGGIO_NON_TROVATA, Map.of());
        }
        assertThat(client.passkeyDi(titolare)).isEqualTo(1);
        assertThat(client.statoDi(ClientPasskey.ELENCO, titolareConPasskey))
                .as("le sessioni del titolare restano")
                .isEqualTo(200);
        assertThat(client.accediConPasskey(dispositivo).getResponse().getStatus()).isEqualTo(204);
    }

    @Test
    @DisplayName("Ogni account vede soltanto le proprie passkey")
    void elencoSoloProprio() throws Exception {
        MockHttpSession prima = client.accediConPassword(client.nuovoAccount("OPT"));
        MockHttpSession seconda = client.accediConPassword(client.nuovoAccount("OPT"));
        String id = client.registra(prima, client.nuovoAutenticatore(), "Della prima");

        assertThat(client.elenco(seconda).getResponse().getContentAsString()).isEqualTo("[]");
        assertThat(client.elenco(prima).getResponse().getContentAsString()).contains(id);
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

        assertThat(opzioni).isEqualTo(403);
        assertThat(rimozione).isEqualTo(403);
        assertThat(client.passkeyDi(account)).isEqualTo(1);
        assertThat(mvc.perform(get(ClientPasskey.ELENCO).session(sessione).with(csrf()))
            .andReturn().getResponse().getStatus())
                .as("la sessione resta valida")
                .isEqualTo(200);
    }
}
