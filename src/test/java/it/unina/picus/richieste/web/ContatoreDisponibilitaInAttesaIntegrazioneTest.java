package it.unina.picus.richieste.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Test di integrazione della user story #263 «Vedere quante richieste di disponibilità attendono
 * una risposta della OPT», richiesti dal task #283 e dai criteri del task di sviluppo #282:
 * endpoint HTTP reali, login reale e PostgreSQL.
 *
 * Ogni test riporta nel nome l'Acceptance Criteria della #263 che verifica (AC1..AC5). I tre
 * criteri di completamento della #282 sono coperti dagli stessi test: badge sulla scheda anche
 * con le richieste inviate selezionate (AC1), conteggio unico per contatto del destinatario
 * autenticato (AC1, AC4), aggiornamento a risposta o chiusura, azzeramento e testo equivalente
 * per i lettori di schermo (AC3, AC5).
 *
 * Il totale del badge non è un dato del server: la dashboard lo ricava da {@code /api/avvisi}
 * (un contatto per avviso {@code RICHIESTA_DISPONIBILITA}) e dalla lettura in blocco
 * {@code /api/contatti-disponibilita?ids=}, contando i contatti con {@code rispondibile}
 * vero. Il test ripete lo stesso calcolo sulle API reali e lo confronta con i contatti in
 * attesa registrati su PostgreSQL. Il disegno del badge, i filtri e la paginazione della lista
 * e l'annuncio per i lettori di schermo sono nella suite JavaScript
 * {@code contatore-disponibilita-opt.test.mjs}; qui si verifica il markup che il server
 * consegna. I segnali che avvisano la pagina aperta di rileggere i dati sono già provati da
 * {@code SegnaliPerAzioneIntegrazioneTest} (#440).
 *
 * Lo scenario nasce dal flusso dell'applicazione: una OPT titolare invia la richiesta, il
 * Banco la prende in carico e interpella le OPT erogatrici. Ogni attore accede con il login
 * reale e opera nella propria sessione. Nel database si inseriscono con {@link DatiSintetici}
 * soltanto account, profili e offerte, che l'applicazione non permette ancora di creare.
 */
@IntegrazionePostgresql
@DisplayName("#263 Contatore delle disponibilità in attesa dell'OPT: integrazione su HTTP e PostgreSQL")
@Tag("issue-263")
class ContatoreDisponibilitaInAttesaIntegrazioneTest {

    private static final String DESCRIZIONE_RISERVATA = "Descrizione riservata a titolare e Banco";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();
    private final Map<UUID, UUID> richiestaDelContatto = new HashMap<>();

    private long misuraId;
    private UUID banco;
    private UUID titolare;
    private UUID optA;
    private UUID optB;
    private UUID optEstranea;

    /**
     * Given comune: due OPT erogatrici di Napoli che offrono la misura, una OPT titolare che
     * invia le richieste, il Banco che le prende in carico e una OPT estranea al flusso.
     */
    @BeforeEach
    void preparaGliAccount() throws Exception {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();
        richiestaDelContatto.clear();

        misuraId = dati.misura("M01");
        banco = dati.banco("Banco di prova");
        titolare = dati.opt("OPT titolare", "napoli");
        optA = optErogatrice("OPT A");
        optB = optErogatrice("OPT B");
        optEstranea = dati.opt("OPT estranea", "napoli");
    }

    // ------------------------------------------------------------------ AC1

    @Test
    @DisplayName("AC1 - ogni OPT conta solo i propri contatti in attesa, non quelli già risposti o chiusi")
    void ac1_ilTotaleContaSoloLeRichiesteInAttesaDiCiascunaOpt() throws Exception {
        UUID inAttesa1 = contattoPer(optA);
        UUID inAttesa2 = contattoPer(optA);
        UUID risposto = contattoPer(optA);
        UUID chiuso = contattoPer(optA);
        UUID inAttesaDiB = contattoPer(optB);
        UUID rispostoDiB = contattoPer(optB);

        rispondi(come(optA), risposto, true).andExpect(status().isOk());
        ritira(chiuso);
        rispondi(come(optB), rispostoDiB, false).andExpect(status().isOk());

        assertTotale(optA, 2);
        assertTotale(optB, 1);
        assertEquals("IN_ATTESA", dati.esitoContatto(inAttesa1));
        assertEquals("IN_ATTESA", dati.esitoContatto(inAttesa2));
        assertEquals("IN_ATTESA", dati.esitoContatto(inAttesaDiB));
    }

    @Test
    @DisplayName("AC1 - un account senza richieste di disponibilità ha totale zero")
    void ac1_senzaRichiesteIlTotaleEZero() throws Exception {
        assertTotale(optA, 0);
        assertTotale(optEstranea, 0);
    }

    @Test
    @DisplayName("AC1 - le richieste inviate dalla OPT non entrano nel totale, anche con la scheda delle inviate")
    void ac1_leRichiesteInviateDallaOptNonEntranoNelTotale() throws Exception {
        UUID mista = optErogatrice("OPT che invia e riceve");
        UUID inviata = inviaEPrendiInCarico(mista);
        UUID ricevuta = contattoPer(mista);

        come(mista).get("/api/richieste/mie")
            .andExpect(status().isOk())
            .andExpect(content().string(containsString(inviata.toString())));
        assertTotale(mista, 1);
        assertEquals("IN_ATTESA", dati.esitoContatto(ricevuta));
    }

    @Test
    @DisplayName("AC1 - il badge è nella scheda delle disponibilità, fuori dal pannello delle richieste inviate")
    void ac1_ilBadgeStaNellaSchedaESiVedeAnchePerLeRichiesteInviate() throws Exception {
        String pagina = paginaOpt(optA);

        String scheda = schedaDisponibilita(pagina);
        assertAll("badge nella scheda delle disponibilità",
            () -> assertTrue(scheda.contains("id=\"contatore-disponibilita\""), "il badge sta dentro la scheda"),
            () -> assertTrue(scheda.contains("data-vista=\"assegnazioni\"")));
        assertTrue(pagina.indexOf("id=\"contatore-disponibilita\"") < pagina.indexOf("id=\"richieste-view-mie\""),
            "il badge sta nell'elenco delle schede, prima dei pannelli: non dipende dalla scheda selezionata");
        assertTrue(tag(pagina, "contatore-disponibilita").contains("hidden"),
            "senza richieste in attesa il badge parte nascosto");
    }

    // ------------------------------------------------------------------ AC2

    @Test
    @DisplayName("AC2 - un nuovo contatto del Banco aumenta il totale della sola OPT interpellata")
    void ac2_unNuovoContattoAumentaIlTotaleDelDestinatario() throws Exception {
        contattoPer(optA);
        contattoPer(optB);
        assertTotale(optA, 1);
        assertTotale(optB, 1);

        UUID nuovo = contattoPer(optA);

        assertTotale(optA, 2);
        assertTotale(optB, 1);
        assertEquals("IN_ATTESA", dati.esitoContatto(nuovo));
        assertEquals(1, avvisiDiDisponibilita(optA, nuovo), "un solo avviso di disponibilità per il nuovo contatto");
    }

    @Test
    @DisplayName("AC2 - il nuovo contatto arriva con i dati letti dalla OPT, senza che lei debba fare nulla")
    void ac2_ilNuovoContattoSiLeggeSubitoDalleApiDellaOpt() throws Exception {
        UUID nuovo = contattoPer(optA);

        come(optA).get("/api/contatti-disponibilita?ids={ids}", nuovo)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].contatto.id").value(nuovo.toString()))
            .andExpect(jsonPath("$[0].contatto.esito").value("IN_ATTESA"))
            .andExpect(jsonPath("$[0].rispondibile").value(true));
    }

    // ------------------------------------------------------------------ AC3

    @Test
    @DisplayName("AC3 - aprire la scheda o il dettaglio non cambia il totale né il contatto")
    void ac3_consultareNonCambiaIlTotale() throws Exception {
        UUID contatto = contattoPer(optA);
        contattoPer(optA);
        assertTotale(optA, 2);

        come(optA).get("/api/contatti-disponibilita/{id}", contatto)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rispondibile").value(true));
        come(optA).get("/richieste/contatti/{id}", contatto).andExpect(status().isOk());
        come(optA).get("/opt/dashboard").andExpect(status().isOk());
        come(optA).get("/api/avvisi").andExpect(status().isOk());

        assertTotale(optA, 2);
        assertEquals("IN_ATTESA", dati.esitoContatto(contatto));
        assertEquals(1, avvisiDiDisponibilita(optA, contatto));
    }

    @ParameterizedTest(name = "AC3 - la risposta confermata (disponibile = {0}) toglie il contatto dal totale")
    @ValueSource(booleans = {true, false})
    void ac3_laRispostaToglieIlContattoDalTotale(boolean disponibile) throws Exception {
        UUID risposto = contattoPer(optA);
        contattoPer(optA);
        assertTotale(optA, 2);

        rispondi(come(optA), risposto, disponibile).andExpect(status().isOk());

        assertTotale(optA, 1);
        assertEquals(disponibile ? "DISPONIBILE" : "NON_DISPONIBILE", dati.esitoContatto(risposto));
        come(optA).get("/api/contatti-disponibilita/{id}", risposto)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rispondibile").value(false));
    }

    @Test
    @DisplayName("AC3 - il ritiro del contatto toglie la richiesta dal totale e la risposta tardiva non la riconta")
    void ac3_ilRitiroDelContattoToglieLaRichiestaDalTotale() throws Exception {
        UUID ritirato = contattoPer(optA);
        contattoPer(optA);
        assertTotale(optA, 2);

        ritira(ritirato);

        assertTotale(optA, 1);
        assertEquals("RITIRATO", dati.esitoContatto(ritirato));
        come(optA).get("/api/avvisi")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.tipo == 'CONTATTO_RITIRATO' && @.contattoId == '" + ritirato + "')]",
                hasSize(1)));

        rispondi(come(optA), ritirato, true).andExpect(status().isConflict());

        assertTotale(optA, 1);
        assertEquals("RITIRATO", dati.esitoContatto(ritirato), "la risposta tardiva non registra nulla");
        come(optA).get("/api/avvisi")
            .andExpect(jsonPath("$[?(@.tipo == 'RISPOSTA_TARDIVA' && @.contattoId == '" + ritirato + "')]",
                hasSize(1)));
    }

    @Test
    @DisplayName("AC3 - l'annullamento della richiesta chiude il contatto e lo toglie dal totale")
    void ac3_lAnnullamentoDellaRichiestaToglieIlContattoDalTotale() throws Exception {
        UUID chiuso = contattoPer(optA);
        contattoPer(optA);
        assertTotale(optA, 2);

        come(titolare).post("/api/richieste/{id}/annullamento", "{\"motivo\": \"Motivo sintetico\"}",
            richiestaDelContatto.get(chiuso)).andExpect(status().isOk());

        assertTotale(optA, 1);
        assertEquals("RITIRATO", dati.esitoContatto(chiuso), "l'annullamento ritira il contatto in attesa");
        come(optA).get("/api/contatti-disponibilita/{id}", chiuso)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rispondibile").value(false));
    }

    @Test
    @DisplayName("AC3 - quando l'ultimo contatto è gestito il totale va a zero e lo storico resta consultabile")
    void ac3_aZeroNessunContattoEInAttesa() throws Exception {
        UUID risposto = contattoPer(optA);
        UUID ritirato = contattoPer(optA);
        UUID annullato = contattoPer(optA);
        assertTotale(optA, 3);

        rispondi(come(optA), risposto, true).andExpect(status().isOk());
        ritira(ritirato);
        come(titolare).post("/api/richieste/{id}/annullamento", "{\"motivo\": \"Motivo sintetico\"}",
            richiestaDelContatto.get(annullato)).andExpect(status().isOk());

        assertTotale(optA, 0);
        come(optA).get("/api/contatti-disponibilita?ids={ids}", risposto + "," + ritirato + "," + annullato)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(3)))
            .andExpect(jsonPath("$[?(@.rispondibile == true)]", hasSize(0)));
    }

    // ------------------------------------------------------------------ AC4

    @Test
    @DisplayName("AC4 - un contatto di un altro account non compare negli avvisi né nelle letture della OPT")
    void ac4_unaOptNonVedeNeContaIContattiDiUnAltroAccount() throws Exception {
        UUID suo = contattoPer(optA);
        UUID altrui = contattoPer(optB);

        come(optA).get("/api/avvisi")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.contattoId == '" + altrui + "')]", hasSize(0)));
        come(optA).get("/api/contatti-disponibilita?ids={ids}", suo + "," + altrui)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].contatto.id").value(suo.toString()))
            .andExpect(jsonPath("$[0].contatto.erogatoreId").value(optA.toString()))
            .andExpect(content().string(not(containsString(altrui.toString()))));
        come(optA).get("/api/contatti-disponibilita/{id}", altrui).andExpect(status().isForbidden());

        assertTotale(optA, 1);
        assertTotale(optB, 1);
    }

    @Test
    @DisplayName("AC4 - le OPT che non sono destinatarie non leggono i contatti e il Banco non usa la lettura delle OPT")
    void ac4_chiNonEDestinatarioNonLeggeIContatti() throws Exception {
        UUID contatto = contattoPer(optA);

        for (UUID estraneo : List.of(optB, optEstranea, titolare)) {
            come(estraneo).get("/api/contatti-disponibilita?ids={ids}", contatto)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
            come(estraneo).get("/api/avvisi")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.contattoId == '" + contatto + "')]", hasSize(0)));
            assertTotale(estraneo, 0);
        }
        come(banco).get("/api/contatti-disponibilita?ids={ids}", contatto).andExpect(status().isForbidden());
    }

    /**
     * Il conteggio per contatto e non per avviso, con avvisi duplicati nei dati letti dalla pagina,
     * è provato dalla suite JavaScript (contatore-disponibilita-opt.test.mjs, test sul contatto con
     * più avvisi): la deduplica vive nella dashboard e non nelle API. Qui si verifica ciò che il
     * server consegna: dopo ritiro e risposta tardiva il contatto ha tre avvisi, ma nessuno lo
     * riporta tra le richieste in attesa.
     */
    @Test
    @DisplayName("AC4 - gli avvisi di ritiro e di risposta tardiva non riportano il contatto nel totale")
    void ac4_gliAvvisiDiRitiroERispostaTardivaNonRiportanoIlContattoNelTotale() throws Exception {
        UUID ritirato = contattoPer(optA);
        UUID inAttesa = contattoPer(optA);
        assertEquals(1, avvisiDelContatto(optA, ritirato), "all'inizio un solo avviso per il contatto");
        assertTotale(optA, 2);

        ritira(ritirato);
        rispondi(come(optA), ritirato, true).andExpect(status().isConflict());

        assertEquals(3, avvisiDelContatto(optA, ritirato), "richiesta, ritiro e risposta tardiva");
        assertEquals(1, avvisiDelContatto(optA, inAttesa), "l'altro contatto ha il solo avviso di richiesta");
        assertTotale(optA, 1);
    }

    @Test
    @DisplayName("AC4 - con un contatto già in attesa un secondo interpello riceve 409 generico e non crea contatti")
    void ac4_unSecondoInterpelloConUnContattoInAttesaEConflitto() throws Exception {
        UUID contatto = contattoPer(optA);
        UUID richiesta = richiestaDelContatto.get(contatto);

        for (UUID erogatore : List.of(optA, optB)) {
            come(banco).post("/api/richieste/{id}/contatti",
                    "{\"erogatoreId\": \"" + erogatore + "\", \"ambito\": \"STESSO_COMUNE\"}", richiesta)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codice").value("CONFLICT"))
                .andExpect(jsonPath("$.messaggio").value(containsString("in conflitto con i dati")));
        }

        assertEquals(1, dati.contatti(richiesta), "gli interpelli respinti non creano contatti");
        assertEquals(1, dati.contattiInAttesa(richiesta));
        assertTotale(optA, 1);
        assertTotale(optB, 0);
    }

    @Test
    @DisplayName("AC4 - sulla stessa richiesta la risposta di una OPT non cambia il totale dell'altra")
    void ac4_laRispostaDiUnaOptNonCambiaIlTotaleDellAltra() throws Exception {
        UUID richiesta = inviaEPrendiInCarico(titolare);

        UUID perA = interpella(richiesta, optA);
        assertTotale(optA, 1);
        assertTotale(optB, 0);

        rispondi(come(optA), perA, false).andExpect(status().isOk());
        assertTotale(optA, 0);
        assertTotale(optB, 0);

        UUID perB = interpella(richiesta, optB);
        assertTotale(optA, 0);
        assertTotale(optB, 1);

        rispondi(come(optB), perB, true).andExpect(status().isOk());
        assertTotale(optA, 0);
        assertTotale(optB, 0);
        assertEquals("NON_DISPONIBILE", dati.esitoContatto(perA));
        assertEquals("DISPONIBILE", dati.esitoContatto(perB));
    }

    // ------------------------------------------------------------------ AC5

    @Test
    @DisplayName("AC5 - la scheda ha un testo per i lettori di schermo e il numero non è letto due volte")
    void ac5_laPaginaOffreIlTestoEquivalenteAlBadge() throws Exception {
        String pagina = paginaOpt(optA);

        String scheda = tag(pagina, "richieste-tab-assegnazioni");
        String badge = tag(pagina, "contatore-disponibilita");
        String annuncio = tag(pagina, "attesa-disponibilita");
        assertAll("accessibilità del badge",
            () -> assertTrue(scheda.contains("aria-describedby=\"attesa-disponibilita\""),
                "la scheda è descritta dal testo con il totale"),
            () -> assertTrue(badge.contains("aria-hidden=\"true\""),
                "il numero visivo è nascosto ai lettori di schermo: il totale lo dà il testo"),
            () -> assertTrue(annuncio.contains("role=\"status\""), "il totale è annunciato come stato"),
            () -> assertTrue(annuncio.contains("sr-only"), "il testo è disponibile solo ai lettori di schermo"));
    }

    @Test
    @DisplayName("AC5 - il nome della scheda resta «Richieste di disponibilità», anche senza il colore del badge")
    void ac5_ilNomeDellaSchedaNonDipendeDalColore() throws Exception {
        String pagina = paginaOpt(optA);

        String scheda = schedaDisponibilita(pagina);
        String testoVisibile = scheda.replaceAll("<span[^>]*id=\"contatore-disponibilita\"[^>]*></span>", "")
            .replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        assertTrue(testoVisibile.endsWith("Richieste di disponibilità"), "nome della scheda: " + testoVisibile);
        assertFalse(pagina.contains(DESCRIZIONE_RISERVATA), "la pagina non contiene dati delle pratiche");
    }

    // ------------------------------------------------------------------ passi del flusso

    /** Sessione autenticata dell'account, aperta al primo uso e riusata nel resto del test. */
    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }

    /** OPT di Napoli che offre la misura: compare fra i candidati dello stesso comune. */
    private UUID optErogatrice(String nome) {
        UUID opt = dati.opt(nome, "napoli");
        dati.offerta(opt, misuraId);
        return opt;
    }

    /** L'OPT indicata invia una richiesta per la misura di prova e il Banco la prende in carico. */
    private UUID inviaEPrendiInCarico(UUID mittente) throws Exception {
        String invio = "{\"misuraId\": " + misuraId + ", \"tipoDestinatario\": \"PERSONA\","
            + " \"comuneCodice\": \"napoli\", \"description\": \"" + DESCRIZIONE_RISERVATA + "\"}";
        String creata = come(mittente).post("/api/richieste", invio)
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(creata, "$.id"));

        come(banco).post("/api/richieste/{id}/presa-in-carico", null, id)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stato").value("PRESA_IN_CARICO"));
        return id;
    }

    /** Il Banco chiede la disponibilità all'erogatore, candidato nello stesso comune della richiesta. */
    private UUID interpella(UUID richiesta, UUID erogatore) throws Exception {
        String creato = come(banco)
            .post("/api/richieste/{id}/contatti",
                "{\"erogatoreId\": \"" + erogatore + "\", \"ambito\": \"STESSO_COMUNE\"}", richiesta)
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.esito").value("IN_ATTESA"))
            .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(creato, "$.id"));
    }

    /** Una nuova richiesta della OPT titolare, presa in carico, con un contatto in attesa per l'erogatore. */
    private UUID contattoPer(UUID erogatore) throws Exception {
        UUID richiesta = inviaEPrendiInCarico(titolare);
        UUID contatto = interpella(richiesta, erogatore);
        richiestaDelContatto.put(contatto, richiesta);
        return contatto;
    }

    private void ritira(UUID contatto) throws Exception {
        come(banco).post("/api/richieste/{id}/contatti/{contatto}/ritiro", null,
            richiestaDelContatto.get(contatto), contatto).andExpect(status().isOk());
    }

    private static ResultActions rispondi(SessioneDiProva sessione, UUID contatto, boolean disponibile)
        throws Exception {
        return sessione.post(
            "/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": " + disponibile + "}", contatto);
    }

    private String paginaOpt(UUID opt) throws Exception {
        return come(opt).get("/opt/dashboard")
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** Intera scheda «Richieste di disponibilità», dal tag di apertura del pulsante alla sua chiusura. */
    private static String schedaDisponibilita(String pagina) {
        int id = pagina.indexOf("id=\"richieste-tab-assegnazioni\"");
        assertTrue(id > 0, "la scheda «Richieste di disponibilità» è nella pagina");
        int inizio = pagina.lastIndexOf("<button", id);
        return pagina.substring(inizio, pagina.indexOf("</button>", id) + "</button>".length());
    }

    /** Tag di apertura dell'elemento con l'id indicato, con tutti i suoi attributi. */
    private static String tag(String pagina, String id) {
        Matcher trovato = Pattern.compile("<[a-z]+\\s[^>]*id=\"" + Pattern.quote(id) + "\"[^>]*>").matcher(pagina);
        assertTrue(trovato.find(), "la pagina contiene l'elemento " + id);
        return trovato.group();
    }

    // ------------------------------------------------------------------ verifiche ricorrenti

    /**
     * Totale come lo calcola la dashboard della OPT: un contatto per ogni avviso di disponibilità
     * letto da {@code /api/avvisi}, poi solo quelli che la lettura in blocco dà come rispondibili.
     */
    private int totaleInAttesa(UUID opt) throws Exception {
        SessioneDiProva sessione = come(opt);
        String avvisi = sessione.get("/api/avvisi")
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<String> contatti = JsonPath.read(avvisi, "$[?(@.tipo == 'RICHIESTA_DISPONIBILITA')].contattoId");
        List<String> unici = contatti.stream().distinct().toList();
        if (unici.isEmpty()) {
            return 0;
        }
        String dettagli = sessione.get("/api/contatti-disponibilita?ids={ids}", String.join(",", unici))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<Object> rispondibili = JsonPath.read(dettagli, "$[?(@.rispondibile == true)]");
        return rispondibili.size();
    }

    /** Contatti dell'account ancora in attesa, come registrati su PostgreSQL. */
    private int inAttesaSuPostgres(UUID opt) {
        return jdbc.queryForObject(
            "select count(*) from richieste_contatti_disponibilita where erogatore_id = ? and esito = 'IN_ATTESA'",
            Integer.class, opt);
    }

    /** Due verifiche distinte: il totale mostrato dalle API e quello registrato su PostgreSQL. */
    private void assertTotale(UUID opt, int atteso) throws Exception {
        assertAll("totale della OPT",
            () -> assertEquals(atteso, totaleInAttesa(opt), "totale calcolato da avvisi e letture dei contatti"),
            () -> assertEquals(atteso, inAttesaSuPostgres(opt), "contatti in attesa su PostgreSQL"));
    }

    /** Avvisi di qualunque tipo che l'account legge da /api/avvisi per il contatto. */
    private int avvisiDelContatto(UUID opt, UUID contatto) throws Exception {
        String avvisi = come(opt).get("/api/avvisi")
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<Object> trovati = JsonPath.read(avvisi, "$[?(@.contattoId == '" + contatto + "')]");
        return trovati.size();
    }

    /** Avvisi di richiesta di disponibilità che l'account vede per il contatto. */
    private int avvisiDiDisponibilita(UUID opt, UUID contatto) throws Exception {
        String avvisi = come(opt).get("/api/avvisi")
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<Object> trovati = JsonPath.read(avvisi,
            "$[?(@.tipo == 'RICHIESTA_DISPONIBILITA' && @.contattoId == '" + contatto + "')]");
        return trovati.size();
    }
}
