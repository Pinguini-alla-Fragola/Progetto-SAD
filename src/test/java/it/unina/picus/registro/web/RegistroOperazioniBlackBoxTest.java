package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import it.unina.picus.registro.web.ClientRegistro.PaginaLetta;
import it.unina.picus.registro.web.ClientRegistro.Sessione;
import it.unina.picus.registro.web.ClientRegistro.VoceLetta;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.web.LimitatoreAccessiDiProva;

import com.jayway.jsonpath.JsonPath;

/**
 * Test black box della #376 sui criteri di accettazione della User Story #373 "Consultare il registro delle
 * operazioni con esito, orario e indirizzo IP".
 *
 * Fonti. Gli esiti attesi vengono dagli 8 criteri della #373 e dai criteri di completamento della #376. Nei nomi
 * dei test CA-nn indica l'n-esimo criterio della #373: CA-01 operazione, account, ruolo, esito, data, ora e IP senza
 * contenuti; CA-02 anche le operazioni rifiutate o fallite; CA-03 accessi con credenziali errate senza password né
 * email; CA-04 IP del proxy fidato, X-Forwarded-For ignorato senza; CA-05 consultazione del Banco dalla voce più
 * recente, a pagine, con filtri; CA-06 nessuna lettura per OPT, Operatori e utenti non autenticati, né da
 * interfaccia né da API; CA-07 voci non modificabili né cancellabili, eliminate alla scadenza; CA-08 nessun dato
 * degli assistiti, descrizione di richieste, testo di comunicazioni, password, token o link monouso.
 *
 * Approccio. I test passano solo dalle rotte HTTP reali, con la catena di Spring Security attiva, il login JSON e il
 * token CSRF (ClientRegistro). Il registro si osserva solo come lo vede il Banco, da GET /api/registro/operazioni.
 * Il database si usa soltanto per preparare gli account (DatiSintetici) e per svuotare il registro prima di ogni
 * test, così i conteggi non dipendono dagli altri test. Prima di ogni test si azzera anche il limitatore degli
 * accessi falliti, che vive in memoria nel contesto condiviso, e i login falliti che servono solo a produrre voci
 * usano ogni volta un'email sintetica diversa. MockMvc presenta ogni richiesta dall'indirizzo 127.0.0.1: è l'IP
 * atteso nelle voci. L'indirizzo dietro un proxy reale si verifica su Tomcat nelle sottoclassi di
 * IndirizzoClienteTomcat. In questo contesto la protezione delle impostazioni del Banco è spenta: la lettura del
 * registro con la protezione attiva e lo sblocco riuscito delle impostazioni sono in RegistroProtezioneBlackBoxTest.
 *
 * Tecniche. Classi di equivalenza su gruppo di operazioni, esito (riuscita e rifiutata), attore (Banco, OPT,
 * Operatore, anonimo) e metodo HTTP; test negativi sempre affiancati dal caso positivo, perché un registro che
 * annota tutto o che nega tutto non superi la suite.
 *
 * Esecuzione: tag blackbox, US-373 e task-376; richiede Docker attivo per PostgreSQL 17.
 */
@IntegrazionePostgresql
@Tag("blackbox")
@Tag("US-373")
@Tag("task-376")
@DisplayName("#376 Black box: registro delle operazioni (US #373)")
class RegistroOperazioniBlackBoxTest {

    private static final String IP_CLIENT = "127.0.0.1";
    private static final String SCHEDE = "/api/monitoraggio/schede";
    private static final String SCHEDA_OPT = """
            {"attivita":{"nuclei":{"incontrati":10,"serviziPubblici":2,"serviziPrivati":1},
            "destinatari":{"donne":5,"uomini":4},"eta":{"minori":2,"da18a29":3,"da30a64":4,"da65":0},
            "diCui":{"disabilita":1,"paesiTerzi":1,"stranieriMinoranze":1,"senzaDimora":1}}}""";
    private static final String DESCRIZIONE_RISERVATA = "Descrizione riservata della prova sul registro";
    private static final String TESTO_RISERVATO = "Testo riservato della comunicazione di prova";
    private static final String PASSWORD_SBAGLIATA = "password-sbagliata-del-registro";
    private static final String PRIVACY = "/api/richieste/privacy";
    private static final String TOKEN_MONOUSO = "TokenMonousoDiProvaDelRegistro376xyzABCDEFGHIJ";
    private static final String NUOVA_PASSWORD = "nuova-password-del-registro-376";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private ApplicationContext contesto;

    private DatiSintetici dati;
    private ClientRegistro client;
    private UUID banco;
    private UUID opt;
    private UUID altraOpt;
    private UUID operatore;
    private long misura;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        jdbc.update("delete from registro_operazioni");
        LimitatoreAccessiDiProva.azzera(contesto);
        client = new ClientRegistro(mvc, jdbc, encoder);
        misura = dati.misura("M01");
        banco = dati.banco("Banco del registro");
        opt = dati.opt("OPT Aurora", "napoli");
        altraOpt = dati.opt("OPT Borea", "napoli");
        operatore = dati.operatore("Operatore del registro", "INTERNO_BANCO", "napoli", false);
    }

    @AfterEach
    void ripristina() {
        jdbc.update("delete from registro_operazioni");
        dati.svuota();
    }

    /** Esegue l'operazione e restituisce la voce più recente con quel codice, letta dal Banco. */
    private VoceLetta esegui(Sessione chi, MockHttpServletRequestBuilder richiesta, String json, int statoAtteso,
                             String codice, Sessione lettore) throws Exception {
        Instant prima = Instant.now().truncatedTo(ChronoUnit.MICROS);
        MockHttpServletResponse risposta = (json == null ? chi.esegui(richiesta) : chi.json(richiesta, json))
            .andReturn().getResponse();
        Instant dopo = Instant.now();
        assertThat(risposta.getStatus()).as("stato della risposta a %s", codice).isEqualTo(statoAtteso);

        PaginaLetta pagina = lettore.registro("operazione=" + codice);
        assertThat(pagina.voci()).as("voci di %s", codice).isNotEmpty();
        VoceLetta voce = pagina.prima();
        assertThat(voce.istante()).as("data e ora di %s", codice).isBetween(prima, dopo);
        assertThat(voce.indirizzoIp()).as("IP di %s", codice).isEqualTo(IP_CLIENT);
        assertThat(voce.etichettaOperazione()).as("nome di %s", codice).isNotBlank().isNotEqualTo(codice);
        return voce;
    }

    private static void assertVoce(VoceLetta voce, String esito, UUID account, String ruolo) {
        assertThat(voce.esito()).as("esito di %s", voce.operazione()).isEqualTo(esito);
        assertThat(voce.accountId()).as("account di %s", voce.operazione()).isEqualTo(account);
        assertThat(voce.ruolo()).as("ruolo di %s", voce.operazione()).isEqualTo(ruolo);
    }

    // CA-01 e CA-02: per ogni gruppo una voce riuscita e una rifiutata

    @Test
    @DisplayName("CA-01/CA-02 Accessi: login riuscito con account e ruolo, login rifiutato senza account")
    void gruppoAccessi() throws Exception {
        Sessione lettore = client.accedi(banco);
        Instant prima = Instant.now().truncatedTo(ChronoUnit.MICROS);
        client.accedi(opt);
        Instant dopo = Instant.now();

        VoceLetta riuscito = lettore.registro("operazione=ACCESSO&account=" + opt).prima();
        assertVoce(riuscito, "RIUSCITA", opt, "OPT");
        assertThat(riuscito.istante()).isBetween(prima, dopo);
        assertThat(riuscito.indirizzoIp()).isEqualTo(IP_CLIENT);
        assertThat(riuscito.nomeAccount()).isEqualTo("OPT Aurora");

        VoceLetta rifiutato = esegui(client.anonima(), post(ClientRegistro.LOGIN),
            "{\"email\": \"" + client.email(opt) + "\", \"password\": \"" + PASSWORD_SBAGLIATA + "\"}", 401,
            "ACCESSO", lettore);
        assertVoce(rifiutato, "NEGATA", null, null);
        assertThat(rifiutato.etichettaEsito()).isEqualTo("Negata");
    }

    @Test
    @DisplayName("CA-01/CA-02 Utenze: revoca di un'OPT riuscita per il Banco, negata a un'OPT")
    void gruppoUtenze() throws Exception {
        Sessione lettore = client.accedi(banco);

        VoceLetta riuscita = esegui(lettore, post("/api/opt/{id}/revoca", altraOpt), null, 200, "OPT_REVOCA",
            lettore);
        assertVoce(riuscita, "RIUSCITA", banco, "BANCO");
        assertThat(riuscita.risorsa()).isEqualTo(altraOpt.toString());

        VoceLetta negata = esegui(client.accedi(opt), post("/api/opt/{id}/revoca", UUID.randomUUID()), null, 403,
            "OPT_REVOCA", lettore);
        assertVoce(negata, "NEGATA", opt, "OPT");
    }

    @Test
    @DisplayName("CA-01/CA-02 Richieste: invio riuscito per l'OPT, negato al Banco")
    void gruppoRichieste() throws Exception {
        Sessione lettore = client.accedi(banco);
        String richiesta = """
                {"misuraId": %d, "tipoDestinatario": "PERSONA", "comuneCodice": "napoli", "description": "%s"}
                """.formatted(misura, DESCRIZIONE_RISERVATA);

        VoceLetta riuscita = esegui(client.accedi(opt), post("/api/richieste"), richiesta, 201, "RICHIESTA_INVIO",
            lettore);
        assertVoce(riuscita, "RIUSCITA", opt, "OPT");

        VoceLetta negata = esegui(lettore, post("/api/richieste"), richiesta, 403, "RICHIESTA_INVIO", lettore);
        assertVoce(negata, "NEGATA", banco, "BANCO");
    }

    @Test
    @DisplayName("CA-01/CA-02 Comunicazioni: invio riuscito per il Banco, negato a un'OPT")
    void gruppoComunicazioni() throws Exception {
        Sessione lettore = client.accedi(banco);
        String comunicazione = """
                {"titolo": "Avviso di prova", "contenuto": "%s", "destinatariTipo": "TUTTE_LE_OPT"}
                """.formatted(TESTO_RISERVATO);

        VoceLetta riuscita = esegui(lettore, post("/api/comunicazioni"), comunicazione, 201, "COMUNICAZIONE_INVIO",
            lettore);
        assertVoce(riuscita, "RIUSCITA", banco, "BANCO");

        VoceLetta negata = esegui(client.accedi(opt), post("/api/comunicazioni"), comunicazione, 403,
            "COMUNICAZIONE_INVIO", lettore);
        assertVoce(negata, "NEGATA", opt, "OPT");
    }

    @Test
    @DisplayName("CA-01/CA-02 Catalogo: dichiarazione di un'offerta riuscita per l'OPT, negata al Banco")
    void gruppoCatalogo() throws Exception {
        Sessione lettore = client.accedi(banco);
        String offerta = "{\"tramiteProfessionista\": false}";

        VoceLetta riuscita = esegui(client.accedi(opt), put("/api/catalogo/offerte-opt/misure/{id}", misura),
            offerta, 204, "OFFERTA_DICHIARAZIONE", lettore);
        assertVoce(riuscita, "RIUSCITA", opt, "OPT");
        assertThat(riuscita.risorsa()).isEqualTo(String.valueOf(misura));

        VoceLetta negata = esegui(lettore, put("/api/catalogo/offerte-opt/misure/{id}", misura), offerta, 403,
            "OFFERTA_DICHIARAZIONE", lettore);
        assertVoce(negata, "NEGATA", banco, "BANCO");
    }

    @Test
    @DisplayName("CA-01/CA-02 Monitoraggio: invio di una scheda riuscito per l'OPT, in conflitto se ripetuto, negato "
        + "al Banco")
    void gruppoMonitoraggio() throws Exception {
        Sessione lettore = client.accedi(banco);
        Sessione sessioneOpt = client.accedi(opt);

        VoceLetta riuscita = esegui(sessioneOpt,
            post(SCHEDE).param("anno", "2026").param("trimestre", "2"), SCHEDA_OPT, 201, "SCHEDA_INVIO", lettore);
        assertVoce(riuscita, "RIUSCITA", opt, "OPT");

        VoceLetta conflitto = esegui(sessioneOpt,
            post(SCHEDE).param("anno", "2026").param("trimestre", "2"), SCHEDA_OPT, 409, "SCHEDA_INVIO", lettore);
        assertVoce(conflitto, "CONFLITTO", opt, "OPT");
        assertThat(conflitto.etichettaEsito()).isEqualTo("In conflitto");

        VoceLetta negata = esegui(lettore, post(SCHEDE).param("anno", "2026").param("trimestre", "3"), SCHEDA_OPT,
            403, "SCHEDA_INVIO", lettore);
        assertVoce(negata, "NEGATA", banco, "BANCO");
    }

    @Test
    @DisplayName("CA-01/CA-02 Impostazioni del Banco: modifica dell'oscuramento negata a un'OPT, in conflitto per il "
        + "Banco con una revisione superata")
    void gruppoImpostazioni() throws Exception {
        Sessione lettore = client.accedi(banco);
        String attuale = lettore.esegui(get(PRIVACY).accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        boolean oscuramento = JsonPath.read(attuale, "$.oscuramentoAttivo");
        Number revisione = JsonPath.read(attuale, "$.versioneRecord");
        String superata = "{\"oscuramentoAttivo\": " + oscuramento + ", \"versioneRecord\": "
            + (revisione.longValue() + 1) + "}";

        VoceLetta conflitto = esegui(lettore, put(PRIVACY), superata, 409, "IMPOSTAZIONI_PRIVACY", lettore);
        assertVoce(conflitto, "CONFLITTO", banco, "BANCO");

        VoceLetta negata = esegui(client.accedi(opt), put(PRIVACY), superata, 403, "IMPOSTAZIONI_PRIVACY",
            lettore);
        assertVoce(negata, "NEGATA", opt, "OPT");
        assertThat(lettore.esegui(get(PRIVACY).accept(MediaType.APPLICATION_JSON)).andReturn().getResponse()
            .getContentAsString()).as("nessuna modifica dell'impostazione").isEqualTo(attuale);
    }

    @Test
    @DisplayName("CA-02 Un comando con dati non validi si annota come non valido, non come riuscito")
    void datiNonValidi() throws Exception {
        Sessione lettore = client.accedi(banco);

        VoceLetta voce = esegui(lettore, post("/api/comunicazioni"), "{\"titolo\": \"\", \"contenuto\": \"\"}", 400,
            "COMUNICAZIONE_INVIO", lettore);

        assertVoce(voce, "NON_VALIDA", banco, "BANCO");
        assertThat(voce.etichettaEsito()).isEqualTo("Dati non validi");
    }

    // CA-03: accessi con credenziali errate

    @Test
    @DisplayName("CA-03 Accesso fallito senza email né password: voce negata senza account")
    void accessoSenzaCredenziali() throws Exception {
        Sessione lettore = client.accedi(banco);

        for (String corpo : List.of("{}", "{\"email\": \"\", \"password\": \"\"}", "{\"email\": null}")) {
            VoceLetta voce = esegui(client.anonima(), post(ClientRegistro.LOGIN), corpo, 401, "ACCESSO", lettore);
            assertVoce(voce, "NEGATA", null, null);
        }
        assertThat(lettore.registro("operazione=ACCESSO&esito=NEGATA").totale()).isEqualTo(3);
    }

    @Test
    @DisplayName("CA-03 Accesso fallito dal modulo di login, senza campi: voce negata senza account")
    void accessoDalModuloSenzaCampi() throws Exception {
        Sessione lettore = client.accedi(banco);

        VoceLetta voce = esegui(client.anonima(), post("/login"), null, 302, "ACCESSO", lettore);

        assertVoce(voce, "NEGATA", null, null);
    }

    @Test
    @DisplayName("CA-03 Credenziali errate: la voce non contiene né la password né l'email digitate")
    void credenzialiErrateSenzaDati() throws Exception {
        Sessione lettore = client.accedi(banco);
        String email = client.email(opt);

        esegui(client.anonima(), post(ClientRegistro.LOGIN),
            "{\"email\": \"" + email + "\", \"password\": \"" + PASSWORD_SBAGLIATA + "\"}", 401, "ACCESSO",
            lettore);
        esegui(client.anonima(), post(ClientRegistro.LOGIN),
            "{\"email\": \"nessuno@picus.test\", \"password\": \"" + PASSWORD_SBAGLIATA + "\"}", 401, "ACCESSO",
            lettore);

        String registro = lettore.registro("dimensione=100").json();
        assertThat(registro).doesNotContain(PASSWORD_SBAGLIATA, email, "nessuno@picus.test", "@picus.test");
        assertThat(lettore.registro("operazione=ACCESSO&account=" + opt).totale())
            .as("un tentativo fallito non è attribuito all'account dell'email digitata").isZero();
    }

    // CA-04: indirizzo del client

    @Test
    @DisplayName("CA-04 Senza proxy fidato X-Forwarded-For è ignorato: resta l'indirizzo della connessione")
    void intestazioneProxyIgnorata() throws Exception {
        Sessione lettore = client.accedi(banco);

        VoceLetta voce = esegui(client.anonima(),
            post(ClientRegistro.LOGIN).header("X-Forwarded-For", "203.0.113.7"),
            ClientRegistro.loginSenzaAccount(), 401, "ACCESSO", lettore);

        assertThat(voce.indirizzoIp()).isEqualTo(IP_CLIENT);
        assertThat(lettore.registro("dimensione=100").json()).doesNotContain("203.0.113.7");
    }

    // CA-05: consultazione del Banco

    @Test
    @DisplayName("CA-05 Il Banco legge dalla voce più recente, a pagine, con il totale")
    void paginazioneDallaPiuRecente() throws Exception {
        Sessione lettore = client.accedi(banco);
        for (int i = 0; i < 5; i++) {
            client.anonima().json(post(ClientRegistro.LOGIN), ClientRegistro.loginSenzaAccount())
                .andExpect(status().isUnauthorized());
        }

        PaginaLetta prima = lettore.registro("operazione=ACCESSO&esito=NEGATA&dimensione=2");
        PaginaLetta seconda = lettore.registro("operazione=ACCESSO&esito=NEGATA&dimensione=2&pagina=1");
        PaginaLetta terza = lettore.registro("operazione=ACCESSO&esito=NEGATA&dimensione=2&pagina=2");
        PaginaLetta tutte = lettore.registro("operazione=ACCESSO&esito=NEGATA");

        assertThat(tutte.totale()).isEqualTo(5);
        assertThat(prima.totale()).isEqualTo(5);
        assertThat(prima.voci()).hasSize(2);
        assertThat(seconda.voci()).hasSize(2);
        assertThat(terza.voci()).hasSize(1);
        assertThat(prima.pagina()).isZero();
        assertThat(seconda.pagina()).isEqualTo(1);
        List<VoceLetta> scorse = new ArrayList<>(prima.voci());
        scorse.addAll(seconda.voci());
        scorse.addAll(terza.voci());
        assertThat(scorse).extracting(VoceLetta::id).containsExactlyElementsOf(
            tutte.voci().stream().map(VoceLetta::id).toList());
        assertThat(scorse).extracting(VoceLetta::istante)
            .isSortedAccordingTo(Comparator.<Instant>reverseOrder());
    }

    @Test
    @DisplayName("CA-05 Filtri per periodo, gruppo, operazione, esito, ruolo e account")
    void filtri() throws Exception {
        LocalDate primoGiorno = LocalDate.now(OraDiRoma.FUSO);
        Sessione lettore = client.accedi(banco);
        Sessione sessioneOpt = client.accedi(opt);
        client.accedi(operatore);
        client.anonima().json(post(ClientRegistro.LOGIN), ClientRegistro.loginSenzaAccount())
            .andExpect(status().isUnauthorized());
        sessioneOpt.esegui(delete("/api/impostazioni/sblocco")).andExpect(status().isForbidden());
        lettore.esegui(delete("/api/impostazioni/sblocco")).andExpect(status().isNoContent());

        LocalDate ultimoGiorno = LocalDate.now(OraDiRoma.FUSO);

        // ACCESSO riuscito per Banco, OPT e Operatore; ACCESSO negato anonimo; blocco negato all'OPT e riuscito.
        // Il periodo va dal giorno d'inizio a quello di fine del test, diversi solo a cavallo della mezzanotte.
        assertThat(lettore.registro("").totale()).isEqualTo(6);
        assertThat(lettore.registro("dal=" + primoGiorno + "&al=" + ultimoGiorno).totale()).isEqualTo(6);
        assertThat(lettore.registro("al=" + primoGiorno.minusDays(1)).totale()).isZero();
        assertThat(lettore.registro("gruppo=ACCESSI").totale()).isEqualTo(4);
        assertThat(lettore.registro("gruppo=IMPOSTAZIONI").totale()).isEqualTo(2);
        assertThat(lettore.registro("operazione=IMPOSTAZIONI_BLOCCO&esito=RIUSCITA").voci())
            .singleElement().satisfies(voce -> assertVoce(voce, "RIUSCITA", banco, "BANCO"));
        assertThat(lettore.registro("esito=NON_RIUSCITE").voci()).extracting(VoceLetta::esito)
            .containsOnly("NEGATA").hasSize(2);
        assertThat(lettore.registro("ruolo=OPT").voci()).extracting(VoceLetta::accountId).containsOnly(opt)
            .hasSize(2);
        assertThat(lettore.registro("ruolo=OPERATORE").voci()).singleElement()
            .satisfies(voce -> assertVoce(voce, "RIUSCITA", operatore, "OPERATORE"));
        assertThat(lettore.registro("account=" + opt).voci()).extracting(VoceLetta::operazione)
            .containsExactly("IMPOSTAZIONI_BLOCCO", "ACCESSO");
        assertThat(lettore.registro("gruppo=ACCESSI&operazione=IMPOSTAZIONI_BLOCCO").totale()).isZero();
    }

    @Test
    @DisplayName("CA-05 Un filtro non valido è segnalato sul suo campo e non mostra voci")
    void filtroNonValido() throws Exception {
        Sessione lettore = client.accedi(banco);

        lettore.esegui(get(ClientRegistro.VOCI).param("esito", "CANCELLATA").param("dal", "ieri")
                .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi.esito").exists())
            .andExpect(jsonPath("$.campi.dal").exists())
            .andExpect(jsonPath("$.elementi").doesNotExist());
    }

    @Test
    @DisplayName("CA-05 Il catalogo dei filtri elenca gruppi, esiti e ruoli con i nomi da mostrare")
    void catalogoDeiFiltri() throws Exception {
        Sessione lettore = client.accedi(banco);

        lettore.esegui(get(ClientRegistro.CATALOGO).accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.gruppi[0].codice").value("ACCESSI"))
            .andExpect(jsonPath("$.gruppi[*].codice").value(contains("ACCESSI", "UTENZE",
                "RICHIESTE", "COMUNICAZIONI", "CATALOGO", "MONITORAGGIO", "IMPOSTAZIONI")))
            .andExpect(jsonPath("$.esiti[*].codice").value(contains("RIUSCITA", "NEGATA",
                "NON_VALIDA", "CONFLITTO", "ERRORE")))
            .andExpect(jsonPath("$.ruoli[*].etichetta").value(contains("Banco", "OPT",
                "Operatore")));
    }

    // CA-06: nessuna lettura per OPT, Operatori e utenti non autenticati

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {ClientRegistro.VOCI, ClientRegistro.CATALOGO})
    @DisplayName("CA-06 API: OPT e Operatore ricevono 403, l'utente non autenticato 401; il Banco 200")
    void apiRiservataAlBanco(String percorso) throws Exception {
        client.accedi(opt).esegui(get(percorso).accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isForbidden());
        client.accedi(operatore).esegui(get(percorso).accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isForbidden());
        client.anonima().esegui(get(percorso).accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isUnauthorized());
        client.accedi(banco).esegui(get(percorso).accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk());
    }

    @Test
    @DisplayName("CA-06 Interfaccia: la scheda del registro è solo nell'area del Banco")
    void interfacciaRiservataAlBanco() throws Exception {
        String areaBanco = pagina(client.accedi(banco), "/banco/dashboard", 200);
        String areaOpt = pagina(client.accedi(opt), "/opt/dashboard", 200);
        String areaOperatore = pagina(client.accedi(operatore), "/operatore/dashboard", 200);

        assertThat(areaBanco).contains("id=\"impostazioni-registro\"", "id=\"registro-filtri\"");
        assertThat(areaOpt).doesNotContain("impostazioni-registro", "registro-filtri", "Registro delle operazioni");
        assertThat(areaOperatore).doesNotContain("impostazioni-registro", "registro-filtri",
            "Registro delle operazioni");
        pagina(client.accedi(opt), "/banco/dashboard", 403);
        pagina(client.accedi(operatore), "/banco/dashboard", 403);
    }

    private static String pagina(Sessione sessione, String percorso, int stato) throws Exception {
        MockHttpServletResponse risposta = sessione.esegui(get(percorso).accept(MediaType.TEXT_HTML))
            .andReturn().getResponse();
        assertThat(risposta.getStatus()).as(percorso).isEqualTo(stato);
        return risposta.getContentAsString(StandardCharsets.UTF_8);
    }

    // CA-07: voci non modificabili né cancellabili

    @Test
    @DisplayName("CA-07 Nessun metodo dell'API modifica o cancella le voci, nemmeno per il Banco")
    void vociNonModificabili() throws Exception {
        Sessione lettore = client.accedi(banco);
        client.anonima().json(post(ClientRegistro.LOGIN), ClientRegistro.loginSenzaAccount())
            .andExpect(status().isUnauthorized());
        PaginaLetta prima = lettore.registro("");
        long id = prima.prima().id();
        String corpo = "{\"esito\": \"RIUSCITA\", \"indirizzoIp\": \"10.0.0.1\"}";

        for (MockHttpServletRequestBuilder tentativo : List.of(post(ClientRegistro.VOCI), put(ClientRegistro.VOCI),
            patch(ClientRegistro.VOCI), delete(ClientRegistro.VOCI), put(ClientRegistro.VOCI + "/" + id),
            patch(ClientRegistro.VOCI + "/" + id), delete(ClientRegistro.VOCI + "/" + id),
            post(ClientRegistro.VOCI + "/" + id + "/cancellazione"))) {
            int stato = lettore.json(tentativo, corpo).andReturn().getResponse().getStatus();
            assertThat(stato).as("un comando sul registro non riesce").isBetween(400, 499);
        }

        PaginaLetta dopo = lettore.registro("");
        assertThat(dopo.totale()).isEqualTo(prima.totale());
        assertThat(dopo.voci()).isEqualTo(prima.voci());
    }

    @Test
    @DisplayName("CA-07 Il Banco conosce il periodo, da 1 a 120 mesi, dopo cui le voci si eliminano da sole")
    void periodoDiConservazione() throws Exception {
        client.accedi(banco).esegui(get(ClientRegistro.CATALOGO).accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.conservazioneMesi").value(allOf(greaterThanOrEqualTo(1),
                lessThanOrEqualTo(120))));
    }

    // CA-08: nessun contenuto nelle voci

    @Test
    @DisplayName("CA-08 Descrizioni delle richieste, testi delle comunicazioni ed email digitate non entrano "
        + "nelle voci")
    void nessunContenuto() throws Exception {
        Sessione lettore = client.accedi(banco);
        Sessione sessioneOpt = client.accedi(opt);
        sessioneOpt.json(post("/api/richieste"), """
                {"misuraId": %d, "tipoDestinatario": "PERSONA", "comuneCodice": "napoli", "description": "%s"}
                """.formatted(misura, DESCRIZIONE_RISERVATA)).andExpect(status().isCreated());
        lettore.json(post("/api/comunicazioni"), """
                {"titolo": "Titolo riservato", "contenuto": "%s", "destinatariTipo": "TUTTE_LE_OPT"}
                """.formatted(TESTO_RISERVATO)).andExpect(status().isCreated());
        int recupero = client.anonima().json(post("/api/auth/recupera"), "{\"email\": \"assistito@picus.test\"}")
            .andReturn().getResponse().getStatus();
        assertThat(recupero).isLessThan(300);

        PaginaLetta registro = lettore.registro("dimensione=100");

        assertThat(registro.voci()).extracting(VoceLetta::operazione)
            .contains("RICHIESTA_INVIO", "COMUNICAZIONE_INVIO", "RECUPERO_PASSWORD_RICHIESTA");
        assertThat(registro.json()).doesNotContain(DESCRIZIONE_RISERVATA, TESTO_RISERVATO, "Titolo riservato",
            "assistito@picus.test", "napoli", "PERSONA", ClientRegistro.password());
        assertThat(registro.voci()).extracting(VoceLetta::risorsa)
            .allMatch(risorsa -> risorsa == null || risorsa.matches("[0-9A-Za-z_-]{1,64}"));
    }

    @Test
    @DisplayName("CA-08 Token e link monouso del recupero password e dell'attivazione non entrano nelle voci, né la "
        + "nuova password")
    void nessunTokenMonouso() throws Exception {
        Sessione lettore = client.accedi(banco);
        String corpo = "{\"token\": \"" + TOKEN_MONOUSO + "\", \"nuovaPassword\": \"" + NUOVA_PASSWORD + "\"}";

        for (String[] caso : List.of(new String[] {"/api/auth/recupera/conferma", "RECUPERO_PASSWORD_COMPLETAMENTO"},
            new String[] {"/api/auth/attiva/conferma", "ATTIVAZIONE"})) {
            int stato = client.anonima().json(post(caso[0]), corpo).andReturn().getResponse().getStatus();
            assertThat(stato).as("un token sconosciuto è rifiutato da %s", caso[0]).isBetween(400, 499);

            VoceLetta voce = lettore.registro("operazione=" + caso[1]).prima();
            assertVoce(voce, "NON_VALIDA", null, null);
            assertThat(voce.risorsa()).isNull();
        }

        String registro = lettore.registro("dimensione=100").json();
        assertThat(registro).doesNotContain(TOKEN_MONOUSO, NUOVA_PASSWORD, "token=", "/attiva", "/recupera");
    }
}
