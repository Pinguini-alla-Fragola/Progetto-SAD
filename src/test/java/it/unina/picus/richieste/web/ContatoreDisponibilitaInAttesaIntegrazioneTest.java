package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
 * attesa registrati su PostgreSQL. Il markup del badge si verifica qui, sulla pagina che il
 * server consegna; il disegno del badge, i filtri e la paginazione della lista e l'annuncio per
 * i lettori di schermo sono nella suite JavaScript {@code contatore-disponibilita-opt.test.mjs}.
 * I segnali che avvisano la pagina aperta di rileggere i dati sono già provati da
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
    private static final String RICHIESTA_DISPONIBILITA = "RICHIESTA_DISPONIBILITA";

    /** Account che non sono destinatari del contatto creato per la OPT A. */
    enum Estraneo { OPT_NON_INTERPELLATA, OPT_FUORI_DAL_FLUSSO, TITOLARE }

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
    void preparaGliAccount() {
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

        rispondi(optA, risposto, true).andExpect(status().isOk());
        ritira(chiuso);
        rispondi(optB, rispostoDiB, false).andExpect(status().isOk());

        assertTotale(optA, 2);
        assertTotale(optB, 1);
        assertThat(List.of(inAttesa1, inAttesa2, inAttesaDiB)).extracting(dati::esitoContatto)
            .containsOnly("IN_ATTESA");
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
        assertThat(dati.esitoContatto(ricevuta)).isEqualTo("IN_ATTESA");
    }

    @Test
    @DisplayName("AC1 - il badge è nella scheda delle disponibilità, fuori dai pannelli, e parte nascosto")
    void ac1_ilBadgeStaNellaSchedaESiVedeAnchePerLeRichiesteInviate() throws Exception {
        String pagina = paginaOpt(optA);

        String pannelloInviate = pagina.substring(pagina.indexOf("id=\"richieste-view-mie\""),
            pagina.indexOf("id=\"richieste-view-assegnazioni\""));
        assertSoftly(verifica -> {
            verifica.assertThat(schedaDisponibilita(pagina)).as("il badge sta dentro la scheda delle disponibilità")
                .contains("id=\"contatore-disponibilita\"", "data-vista=\"assegnazioni\"");
            verifica.assertThat(tag(pagina, "richieste-tab-mie")).as("all'apertura è selezionata «Richieste inviate»")
                .contains("aria-selected=\"true\"");
            verifica.assertThat(pagina.indexOf("id=\"contatore-disponibilita\""))
                .as("il badge sta nell'elenco delle schede, prima dei pannelli: non dipende dalla scheda selezionata")
                .isLessThan(pagina.indexOf("id=\"richieste-view-mie\""));
            verifica.assertThat(pannelloInviate).as("nessun badge dentro il pannello delle inviate")
                .doesNotContain("contatore-disponibilita");
            verifica.assertThat(tag(pagina, "contatore-disponibilita")).as("senza richieste in attesa il badge parte nascosto")
                .containsPattern("\\shidden(\\s|=|>)");
        });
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
        assertThat(dati.esitoContatto(nuovo)).isEqualTo("IN_ATTESA");
        assertThat(avvisiDelContatto(optA, nuovo, RICHIESTA_DISPONIBILITA))
            .as("un solo avviso di disponibilità per il nuovo contatto").isOne();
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

        assertRispondibile(contatto, true);
        come(optA).get("/richieste/contatti/{id}", contatto).andExpect(status().isOk());
        paginaOpt(optA);
        avvisi(optA);

        assertTotale(optA, 2);
        assertThat(dati.esitoContatto(contatto)).isEqualTo("IN_ATTESA");
        assertThat(avvisiDelContatto(optA, contatto, RICHIESTA_DISPONIBILITA)).isOne();
    }

    @ParameterizedTest(name = "AC3 - la risposta confermata (disponibile = {0}) toglie il contatto dal totale")
    @ValueSource(booleans = {true, false})
    void ac3_laRispostaToglieIlContattoDalTotale(boolean disponibile) throws Exception {
        UUID risposto = contattoPer(optA);
        contattoPer(optA);
        assertTotale(optA, 2);

        rispondi(optA, risposto, disponibile).andExpect(status().isOk());

        assertTotale(optA, 1);
        assertThat(dati.esitoContatto(risposto)).isEqualTo(disponibile ? "DISPONIBILE" : "NON_DISPONIBILE");
        assertRispondibile(risposto, false);
    }

    @Test
    @DisplayName("AC3 - il ritiro del contatto toglie la richiesta dal totale e la risposta tardiva non la riconta")
    void ac3_ilRitiroDelContattoToglieLaRichiestaDalTotale() throws Exception {
        UUID ritirato = contattoPer(optA);
        contattoPer(optA);
        assertTotale(optA, 2);

        ritira(ritirato);

        assertTotale(optA, 1);
        assertThat(dati.esitoContatto(ritirato)).isEqualTo("RITIRATO");
        assertThat(avvisiDelContatto(optA, ritirato, "CONTATTO_RITIRATO")).isOne();

        rispondi(optA, ritirato, true).andExpect(status().isConflict());

        assertTotale(optA, 1);
        assertThat(dati.esitoContatto(ritirato)).as("la risposta tardiva non registra nulla").isEqualTo("RITIRATO");
        assertThat(avvisiDelContatto(optA, ritirato, "RISPOSTA_TARDIVA")).isOne();
    }

    @Test
    @DisplayName("AC3 - l'annullamento della richiesta chiude il contatto e lo toglie dal totale")
    void ac3_lAnnullamentoDellaRichiestaToglieIlContattoDalTotale() throws Exception {
        UUID chiuso = contattoPer(optA);
        contattoPer(optA);
        assertTotale(optA, 2);

        annullaLaRichiesta(chiuso);

        assertTotale(optA, 1);
        assertThat(dati.esitoContatto(chiuso)).as("l'annullamento ritira il contatto in attesa").isEqualTo("RITIRATO");
        assertRispondibile(chiuso, false);
    }

    @Test
    @DisplayName("AC3 - quando l'ultimo contatto è gestito il totale va a zero e lo storico resta consultabile")
    void ac3_aZeroNessunContattoEInAttesa() throws Exception {
        UUID risposto = contattoPer(optA);
        UUID ritirato = contattoPer(optA);
        UUID annullato = contattoPer(optA);
        assertTotale(optA, 3);

        rispondi(optA, risposto, true).andExpect(status().isOk());
        ritira(ritirato);
        annullaLaRichiesta(annullato);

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

        assertThat(avvisiDelContatto(optA, altrui)).isZero();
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

    @ParameterizedTest(name = "AC4 - {0}: non legge il contatto destinato a un'altra OPT e ha totale zero")
    @EnumSource(Estraneo.class)
    void ac4_chiNonEDestinatarioNonLeggeIContatti(Estraneo chi) throws Exception {
        UUID contatto = contattoPer(optA);
        UUID estraneo = switch (chi) {
            case OPT_NON_INTERPELLATA -> optB;
            case OPT_FUORI_DAL_FLUSSO -> optEstranea;
            case TITOLARE -> titolare;
        };

        come(estraneo).get("/api/contatti-disponibilita?ids={ids}", contatto)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(0)));
        assertThat(avvisiDelContatto(estraneo, contatto)).isZero();
        assertTotale(estraneo, 0);
    }

    @Test
    @DisplayName("AC4 - il Banco non usa la lettura dei contatti riservata alle OPT destinatarie")
    void ac4_ilBancoNonUsaLaLetturaDelleOpt() throws Exception {
        UUID contatto = contattoPer(optA);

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
        assertThat(avvisiDelContatto(optA, ritirato)).as("all'inizio un solo avviso per il contatto").isOne();
        assertTotale(optA, 2);

        ritira(ritirato);
        rispondi(optA, ritirato, true).andExpect(status().isConflict());

        assertThat(avvisiDelContatto(optA, ritirato)).as("richiesta, ritiro e risposta tardiva").isEqualTo(3);
        assertThat(avvisiDelContatto(optA, inAttesa)).as("l'altro contatto ha il solo avviso di richiesta").isOne();
        assertTotale(optA, 1);
    }

    @ParameterizedTest(name = "AC4 - con un contatto già in attesa un nuovo interpello (stesso erogatore = {0}) riceve 409")
    @ValueSource(booleans = {true, false})
    void ac4_unSecondoInterpelloConUnContattoInAttesaEConflitto(boolean stessoErogatore) throws Exception {
        UUID contatto = contattoPer(optA);
        UUID richiesta = richiestaDelContatto.get(contatto);

        come(banco).post("/api/richieste/{id}/contatti", corpoInterpello(stessoErogatore ? optA : optB), richiesta)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.codice").value("CONFLICT"))
            .andExpect(jsonPath("$.messaggio").value(containsString("in conflitto con i dati")));

        assertThat(dati.contatti(richiesta)).as("l'interpello respinto non crea contatti").isOne();
        assertThat(dati.contattiInAttesa(richiesta)).isOne();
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

        rispondi(optA, perA, false).andExpect(status().isOk());
        assertTotale(optA, 0);
        assertTotale(optB, 0);

        UUID perB = interpella(richiesta, optB);
        assertTotale(optA, 0);
        assertTotale(optB, 1);

        rispondi(optB, perB, true).andExpect(status().isOk());
        assertTotale(optA, 0);
        assertTotale(optB, 0);
        assertThat(dati.esitoContatto(perA)).isEqualTo("NON_DISPONIBILE");
        assertThat(dati.esitoContatto(perB)).isEqualTo("DISPONIBILE");
    }

    // ------------------------------------------------------------------ AC5

    @Test
    @DisplayName("AC5 - la scheda ha un testo per i lettori di schermo e il numero non è letto due volte")
    void ac5_laPaginaOffreIlTestoEquivalenteAlBadge() throws Exception {
        String pagina = paginaOpt(optA);

        assertSoftly(verifica -> {
            verifica.assertThat(tag(pagina, "richieste-tab-assegnazioni"))
                .as("la scheda è descritta dal testo con il totale").contains("aria-describedby=\"attesa-disponibilita\"");
            verifica.assertThat(tag(pagina, "contatore-disponibilita"))
                .as("il numero visivo è nascosto ai lettori di schermo: il totale lo dà il testo")
                .contains("aria-hidden=\"true\"");
            verifica.assertThat(tag(pagina, "attesa-disponibilita"))
                .as("il totale è annunciato come stato, solo ai lettori di schermo")
                .contains("role=\"status\"", "sr-only");
        });
    }

    @Test
    @DisplayName("AC5 - il nome della scheda resta «Richieste di disponibilità», anche senza il colore del badge")
    void ac5_ilNomeDellaSchedaNonDipendeDalColore() throws Exception {
        String pagina = paginaOpt(optA);

        String scheda = schedaDisponibilita(pagina);
        int inizioBadge = scheda.indexOf(tag(scheda, "contatore-disponibilita"));
        int fineBadge = scheda.indexOf("</span>", inizioBadge) + "</span>".length();
        String senzaBadge = scheda.substring(0, inizioBadge) + scheda.substring(fineBadge);
        String testoVisibile = senzaBadge.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        assertThat(testoVisibile).as("nome della scheda").endsWith("Richieste di disponibilità");
        assertThat(pagina).as("la pagina non contiene dati delle pratiche").doesNotContain(DESCRIZIONE_RISERVATA);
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
        UUID id = idCreato(come(mittente).post("/api/richieste", invio));

        come(banco).post("/api/richieste/{id}/presa-in-carico", null, id)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stato").value("PRESA_IN_CARICO"));
        return id;
    }

    /** Il Banco chiede la disponibilità all'erogatore, candidato nello stesso comune della richiesta. */
    private UUID interpella(UUID richiesta, UUID erogatore) throws Exception {
        return idCreato(come(banco).post("/api/richieste/{id}/contatti", corpoInterpello(erogatore), richiesta)
            .andExpect(jsonPath("$.esito").value("IN_ATTESA")));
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

    /** La OPT titolare annulla la richiesta da cui nasce il contatto. */
    private void annullaLaRichiesta(UUID contatto) throws Exception {
        come(titolare).post("/api/richieste/{id}/annullamento", "{\"motivo\": \"Motivo sintetico\"}",
            richiestaDelContatto.get(contatto)).andExpect(status().isOk());
    }

    private ResultActions rispondi(UUID opt, UUID contatto, boolean disponibile) throws Exception {
        return come(opt).post(
            "/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": " + disponibile + "}", contatto);
    }

    private static String corpoInterpello(UUID erogatore) {
        return "{\"erogatoreId\": \"" + erogatore + "\", \"ambito\": \"STESSO_COMUNE\"}";
    }

    private static UUID idCreato(ResultActions creazione) throws Exception {
        return UUID.fromString(JsonPath.read(testo(creazione.andExpect(status().isCreated())), "$.id"));
    }

    /** Corpo di una lettura riuscita. */
    private static String corpo(ResultActions lettura) throws Exception {
        return testo(lettura.andExpect(status().isOk()));
    }

    private static String testo(ResultActions risposta) throws Exception {
        return risposta.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String paginaOpt(UUID opt) throws Exception {
        return corpo(come(opt).get("/opt/dashboard"));
    }

    /** Intera scheda «Richieste di disponibilità», dal tag di apertura del pulsante alla sua chiusura. */
    private static String schedaDisponibilita(String pagina) {
        int id = pagina.indexOf("id=\"richieste-tab-assegnazioni\"");
        assertThat(id).as("la scheda «Richieste di disponibilità» è nella pagina").isPositive();
        int inizio = pagina.lastIndexOf("<button", id);
        return pagina.substring(inizio, pagina.indexOf("</button>", id) + "</button>".length());
    }

    /** Tag di apertura dell'elemento con l'id indicato, con tutti i suoi attributi. */
    private static String tag(String pagina, String id) {
        int posizioneId = pagina.indexOf("id=\"" + id + "\"");
        assertThat(posizioneId).as("la pagina contiene l'elemento " + id).isNotNegative();
        int inizio = pagina.lastIndexOf('<', posizioneId);
        return pagina.substring(inizio, pagina.indexOf('>', posizioneId) + 1);
    }

    // ------------------------------------------------------------------ verifiche ricorrenti

    /** Avvisi che l'account legge da {@code /api/avvisi}, come JSON. */
    private String avvisi(UUID account) throws Exception {
        return corpo(come(account).get("/api/avvisi"));
    }

    /** Avvisi di qualunque tipo che l'account legge per il contatto. */
    private int avvisiDelContatto(UUID account, UUID contatto) throws Exception {
        List<Object> trovati = JsonPath.read(avvisi(account), "$[?(@.contattoId == '" + contatto + "')]");
        return trovati.size();
    }

    /** Avvisi del tipo indicato che l'account legge per il contatto. */
    private int avvisiDelContatto(UUID account, UUID contatto, String tipo) throws Exception {
        List<Object> trovati = JsonPath.read(avvisi(account),
            "$[?(@.tipo == '" + tipo + "' && @.contattoId == '" + contatto + "')]");
        return trovati.size();
    }

    /** La OPT A legge il contatto e la sua possibilità di rispondere. */
    private void assertRispondibile(UUID contatto, boolean rispondibile) throws Exception {
        come(optA).get("/api/contatti-disponibilita/{id}", contatto)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rispondibile").value(rispondibile));
    }

    /**
     * Totale come lo calcola la dashboard della OPT: un contatto per ogni avviso di disponibilità
     * letto da {@code /api/avvisi}, poi solo quelli che la lettura in blocco dà come rispondibili.
     */
    private int totaleInAttesa(UUID opt) throws Exception {
        List<String> contatti = JsonPath.read(avvisi(opt),
            "$[?(@.tipo == '" + RICHIESTA_DISPONIBILITA + "')].contattoId");
        List<String> unici = contatti.stream().distinct().toList();
        if (unici.isEmpty()) {
            return 0;
        }
        String dettagli = corpo(come(opt).get("/api/contatti-disponibilita?ids={ids}", String.join(",", unici)));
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
        int dalleApi = totaleInAttesa(opt);
        assertSoftly(verifica -> {
            verifica.assertThat(dalleApi).as("totale calcolato da avvisi e letture dei contatti").isEqualTo(atteso);
            verifica.assertThat(inAttesaSuPostgres(opt)).as("contatti in attesa su PostgreSQL").isEqualTo(atteso);
        });
    }
}
