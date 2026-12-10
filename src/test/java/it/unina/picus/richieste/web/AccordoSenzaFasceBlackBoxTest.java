package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import tools.jackson.databind.json.JsonMapper;

/**
 * Test black box della #327 "Collaudare ricorrenze, autorizzazioni e conferma dell'accordo", sotto-task della
 * User Story #264 "Pubblicare le fasce di disponibilità delle misure offerte da una OPT".
 *
 * Fonti. La #264 è stata chiusa come non pianificata il 09/12/2026 e la PR #443 ha tolto le fasce: la OPT dichiara
 * solo le misure offerte e la modalità di erogazione, il Banco scrive a mano data e ora nel modulo "Registra
 * l'accordo". Gli esiti attesi vengono dai criteri della #264 e dai criteri di completamento della #327 ancora
 * verificabili dopo la #443; il tag US-264 resta solo per la tracciabilità verso quei criteri. Nei nomi dei test
 * CA-nn indica l'n-esimo criterio della #264: CA-03 solo il Banco conferma l'accordo, con data e ora scritte da lui;
 * CA-04 senza calendario il Banco conferma comunque, a qualunque data e ora futura, letta in ora di Roma se scritta
 * senza fuso; CA-05 le modifiche successive all'offerta o al catalogo non toccano l'accordo già confermato; CA-06 un
 * account estraneo non cambia la disponibilità dichiarata da un'altra OPT. I test con prefisso #443 non vengono da
 * un criterio della #264: verificano che il corpo della conferma non accetti più i campi delle fasce. I criteri 1 e
 * 2 (pubblicazione delle fasce e occorrenze delle ricorrenze) non hanno più un comportamento da provare: la loro
 * assenza è verificata da RimozioneFasceTest e da MigrazioneRimozioneFasceTest. L'orario saltato al passaggio
 * all'ora legale è già coperto da ConfermaAccordoORifiutoIntegrazioneTest (#52). I permessi sulla conferma e
 * sull'offerta sono già coperti, caso per caso, da ConfermaAccordoORifiutoIntegrazioneTest (#52) e da
 * OffertaOptIntegrazioneTest (#168); qui si provano solo nell'intreccio tra offerta e accordo.
 *
 * Approccio. I test passano solo dalle rotte HTTP reali, con login, sessione e token CSRF (AccessoDiProva): la
 * pratica arriva In programmazione con invio, presa in carico, contatto, risposta e assegnazione, come nel flusso
 * vero. Il database si usa solo per preparare gli account, le misure e l'offerta iniziale (DatiSintetici).
 * L'accordo si osserva come lo leggono Banco, OPT titolare ed erogatore da GET /api/richieste/{id}.
 *
 * Tecniche. Classi di equivalenza su giorno e orario dell'appuntamento (fine settimana, mezzanotte, festivo, con
 * secondi, orario ripetuto al ritorno dell'ora solare, fuso esplicito), con gli istanti attesi scritti in chiaro e
 * non ricalcolati con lo stesso algoritmo del server; su chi modifica dopo la conferma (OPT erogatrice, OPT estranea, Banco) e su cosa modifica (offerta,
 * stato della misura, erogabilità a distanza); ogni caso negativo è affiancato da quello positivo.
 *
 * Esecuzione: tag blackbox, US-264 e task-327; richiede Docker attivo per PostgreSQL 17.
 */
@IntegrazionePostgresql
@Tag("blackbox")
@Tag("US-264")
@Tag("task-327")
@DisplayName("#327 Black box: conferma dell'accordo senza fasce di disponibilità (US #264)")
class AccordoSenzaFasceBlackBoxTest {

    /** Messaggio di AccordoJson per un campo che la conferma non prevede. */
    private static final String CAMPO_NON_PREVISTO = "Usa solo i campi della conferma";
    private static final String DATA_ORA = "2030-03-14T10:30";
    private static final String LUOGO = "Sede di prova, via Sintetica 1";
    private static final String LINK = "https://videochiamata.example/stanza-327";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();

    private long misura;
    private UUID banco;
    private UUID titolare;
    private UUID erogatrice;
    private UUID optEstranea;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();

        misura = dati.misura("M01");
        banco = dati.banco("Banco della #327");
        titolare = dati.opt("OPT titolare", "napoli");
        erogatrice = dati.opt("OPT erogatrice", "napoli");
        dati.offerta(erogatrice, misura);
        optEstranea = dati.opt("OPT estranea", "napoli");
    }

    // ------------------------------------------------------------------ CA-04 e CA-03

    @ParameterizedTest(name = "CA-04 - il Banco scrive {0}: tutte le parti leggono {1}")
    @CsvSource({
        "2030-03-17T06:47,          2030-03-17T05:47:00Z", // domenica mattina presto, ora solare
        "2030-03-16T23:59,          2030-03-16T22:59:00Z", // sabato, l'ultimo minuto
        "2030-03-18T00:00,          2030-03-17T23:00:00Z", // lunedì, mezzanotte
        "2030-08-15T13:13:27,       2030-08-15T11:13:27Z", // Ferragosto, ora legale e secondi
        "2030-10-27T02:30,          2030-10-27T00:30:00Z", // orario ripetuto al ritorno dell'ora solare: vale il primo
        "2030-03-14T10:30+01:00,    2030-03-14T09:30:00Z", // fuso esplicito, letto così com'è
        "2030-03-14T09:30:00Z,      2030-03-14T09:30:00Z"  // UTC esplicito, letto così com'è
    })
    void ca04_dataOraScrittaAMano(String dataOra, Instant atteso) throws Exception {
        UUID richiesta = inProgrammazione(misura, erogatrice, "STESSO_COMUNE");

        conferma(richiesta, inPresenza(dataOra))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.richiesta.stato").value("CONFERMATA"));

        for (UUID parte : List.of(banco, titolare, erogatrice)) {
            Map<String, Object> accordo = accordo(richiesta, parte);
            assertThat(Instant.parse((String) accordo.get("dataOra")))
                .as("data e ora lette da %s", parte).isEqualTo(atteso);
            assertThat(accordo).as("luogo letto da %s", parte).containsEntry("luogo", LUOGO);
        }
    }

    @ParameterizedTest(name = "#443 - il campo {0} delle fasce rimosse è rifiutato come non previsto e la pratica resta senza accordo")
    @ValueSource(strings = {"fasciaId", "istanteFascia", "occorrenza"})
    void rimozione443_campiDelleFasceRifiutati(String campo) throws Exception {
        UUID richiesta = inProgrammazione(misura, erogatrice, "STESSO_COMUNE");
        Map<String, Object> corpo = inPresenza(DATA_ORA);
        corpo.put(campo, "1");

        conferma(richiesta, corpo)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi.accordo").value(CAMPO_NON_PREVISTO))
            .andExpect(jsonPath("$.campi.length()").value(1));

        assertSenzaAccordo(richiesta);
        // lo stesso corpo senza il campo è accettato
        conferma(richiesta, inPresenza(DATA_ORA)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("CA-03 - l'OPT erogatrice non registra l'accordo al posto del Banco, nemmeno con una data sua")
    void ca03_soloIlBancoConferma() throws Exception {
        UUID richiesta = inProgrammazione(misura, erogatrice, "STESSO_COMUNE");

        come(erogatrice).post("/api/richieste/{id}/conferma", json(inPresenza("2030-03-15T09:00")), richiesta)
            .andExpect(status().isForbidden());
        assertSenzaAccordo(richiesta);

        conferma(richiesta, inPresenza("2030-03-15T09:00")).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ CA-05

    @Test
    @DisplayName("CA-05 - dopo la conferma l'OPT cambia la propria offerta: l'accordo in presenza resta quello approvato")
    void ca05_modificaDellOffertaDopoLaConferma() throws Exception {
        UUID richiesta = confermataInPresenza();
        Map<String, Map<String, Object>> approvato = accordoPerOgniParte(richiesta, erogatrice);

        come(erogatrice).put("/api/catalogo/offerte-opt/misure/{id}", "{\"tramiteProfessionista\": true}", misura)
            .andExpect(status().isNoContent());
        come(banco).get("/api/catalogo/offerte-opt/{optId}", erogatrice)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].tramiteProfessionista").value(true));

        assertThat(accordoPerOgniParte(richiesta, erogatrice)).isEqualTo(approvato);
        assertConfermata(richiesta);
    }

    @Test
    @DisplayName("CA-05 - dopo la conferma il Banco disattiva la misura: l'accordo resta consultabile e invariato")
    void ca05_misuraDisattivataDopoLaConferma() throws Exception {
        UUID richiesta = confermataInPresenza();
        Map<String, Map<String, Object>> approvato = accordoPerOgniParte(richiesta, erogatrice);

        come(banco).post("/api/catalogo/misure/{id}/disattivazione", null, misura)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.attiva").value(false));

        assertThat(accordoPerOgniParte(richiesta, erogatrice)).isEqualTo(approvato);
        assertConfermata(richiesta);
    }

    @Test
    @DisplayName("CA-05 - dopo la conferma a distanza la misura non è più erogabile a distanza: l'accordo resta invariato")
    void ca05_distanzaTolta() throws Exception {
        long remota = dati.misura("M04");
        dati.abilitaADistanza(remota);
        UUID centroPicus = dati.operatore("Centro PICUS", "INTERNO_BANCO", DatiSintetici.COMUNE_LONTANO, true, remota);
        UUID richiesta = inProgrammazione(remota, centroPicus, "CENTRO_PICUS_A_DISTANZA");
        conferma(richiesta, aDistanza()).andExpect(status().isOk());
        Map<String, Map<String, Object>> approvato = accordoPerOgniParte(richiesta, centroPicus);
        assertThat(approvato.get("banco")).containsEntry("link", LINK);

        come(banco).put("/api/catalogo/misure/{id}", json(senzaDistanza(remota)), remota)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.dati.erogabileADistanza").value(false));

        assertThat(accordoPerOgniParte(richiesta, centroPicus)).isEqualTo(approvato);
        assertConfermata(richiesta);
    }

    // ------------------------------------------------------------------ CA-06

    @Test
    @DisplayName("CA-06 - un'OPT estranea che dichiara la stessa misura non cambia l'offerta dell'erogatrice né l'accordo")
    void ca06_optEstraneaNonTocca() throws Exception {
        UUID richiesta = confermataInPresenza();
        List<Object> offertaPrima = leggi(come(banco).get("/api/catalogo/offerte-opt/{optId}", erogatrice)
            .andExpect(status().isOk()), "$");
        Map<String, Map<String, Object>> approvato = accordoPerOgniParte(richiesta, erogatrice);

        come(optEstranea).put("/api/catalogo/offerte-opt/misure/{id}", "{\"tramiteProfessionista\": true}", misura)
            .andExpect(status().isNoContent());

        come(banco).get("/api/catalogo/offerte-opt/{optId}", optEstranea)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].tramiteProfessionista").value(true));
        List<Object> offertaDopo = leggi(come(banco).get("/api/catalogo/offerte-opt/{optId}", erogatrice), "$");
        assertThat(offertaDopo).as("offerta dell'erogatrice").isNotEmpty().isEqualTo(offertaPrima);
        come(optEstranea).get("/api/catalogo/offerte-opt/{optId}", erogatrice)
            .andExpect(status().isForbidden());
        come(optEstranea).get("/api/richieste/{id}", richiesta)
            .andExpect(status().isForbidden())
            .andExpect(content().string(not(containsString(LUOGO))));
        assertThat(accordoPerOgniParte(richiesta, erogatrice)).isEqualTo(approvato);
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

    /** Invio della titolare, presa in carico, contatto, risposta positiva e assegnazione del Banco. */
    private UUID inProgrammazione(long misuraRichiesta, UUID erogatore, String ambito) throws Exception {
        String invio = json(Map.of("misuraId", misuraRichiesta, "tipoDestinatario", "PERSONA",
            "comuneCodice", "napoli", "description", "Descrizione sintetica della #327"));
        UUID richiesta = UUID.fromString(leggi(come(titolare).post("/api/richieste", invio)
            .andExpect(status().isCreated()), "$.id"));
        come(banco).post("/api/richieste/{id}/presa-in-carico", null, richiesta)
            .andExpect(status().isOk());
        String contatto = leggi(come(banco).post("/api/richieste/{id}/contatti",
                json(Map.of("erogatoreId", erogatore.toString(), "ambito", ambito)), richiesta)
            .andExpect(status().isCreated()), "$.id");
        come(erogatore).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": true}", contatto)
            .andExpect(status().isOk());
        come(banco).post("/api/contatti-disponibilita/{id}/assegnazione", null, contatto)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stato").value("IN_PROGRAMMAZIONE"));
        return richiesta;
    }

    private UUID confermataInPresenza() throws Exception {
        UUID richiesta = inProgrammazione(misura, erogatrice, "STESSO_COMUNE");
        conferma(richiesta, inPresenza(DATA_ORA)).andExpect(status().isOk());
        return richiesta;
    }

    private ResultActions conferma(UUID richiesta, Map<String, Object> corpo) throws Exception {
        return come(banco).post("/api/richieste/{id}/conferma", json(corpo), richiesta);
    }

    /** Accordo come lo legge l'account indicato. */
    private Map<String, Object> accordo(UUID richiesta, UUID account) throws Exception {
        return leggi(come(account).get("/api/richieste/{id}", richiesta)
            .andExpect(status().isOk()), "$.accordo");
    }

    /** Accordo letto da Banco, OPT titolare ed erogatore assegnato. */
    private Map<String, Map<String, Object>> accordoPerOgniParte(UUID richiesta, UUID erogatore) throws Exception {
        Map<String, Map<String, Object>> letti = new LinkedHashMap<>();
        letti.put("banco", accordo(richiesta, banco));
        letti.put("titolare", accordo(richiesta, titolare));
        letti.put("erogatore", accordo(richiesta, erogatore));
        letti.values().forEach(letto -> assertThat(letto).as("accordo presente").isNotEmpty());
        return letti;
    }

    private void assertConfermata(UUID richiesta) throws Exception {
        for (UUID account : List.of(banco, titolare)) {
            come(account).get("/api/richieste/{id}", richiesta)
                .andExpect(jsonPath("$.richiesta.stato").value("CONFERMATA"));
        }
    }

    /** Nessuno dei partecipanti vede un accordo e la pratica resta In programmazione. */
    private void assertSenzaAccordo(UUID richiesta) throws Exception {
        for (UUID account : List.of(banco, titolare, erogatrice)) {
            come(account).get("/api/richieste/{id}", richiesta)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.richiesta.stato").value("IN_PROGRAMMAZIONE"))
                .andExpect(jsonPath("$.accordo").doesNotExist());
        }
    }

    /** Dati correnti della misura con l'erogabilità a distanza tolta, come li invierebbe il Banco. */
    private Map<String, Object> senzaDistanza(long id) throws Exception {
        Map<String, Object> letta = leggi(come(banco).get("/api/catalogo/misure/{id}", id)
            .andExpect(status().isOk()), "$.dati");
        Map<String, Object> corpo = new LinkedHashMap<>(letta);
        corpo.put("erogabileADistanza", false);
        corpo.put("attiva", true);
        return corpo;
    }

    // ------------------------------------------------------------------ corpi JSON

    private static Map<String, Object> inPresenza(String dataOra) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("modalita", "IN_PRESENZA");
        corpo.put("dataOra", dataOra);
        corpo.put("luogo", LUOGO);
        corpo.put("nomeReferente", "Referente");
        corpo.put("cognomeReferente", "Sintetico");
        corpo.put("telefonoReferente", "+39 081 000 0000");
        return corpo;
    }

    private static Map<String, Object> aDistanza() {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("modalita", "A_DISTANZA");
        corpo.put("dataOra", DATA_ORA);
        corpo.put("link", LINK);
        return corpo;
    }

    private static String json(Map<String, Object> corpo) {
        return JSON.writeValueAsString(corpo);
    }

    private static <T> T leggi(ResultActions risposta, String percorso) throws Exception {
        return JsonPath.read(risposta.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), percorso);
    }
}
