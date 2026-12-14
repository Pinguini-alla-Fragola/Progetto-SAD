package it.unina.picus.richieste.web;

import static it.unina.picus.shared.OrariOfferta.singola;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.AttesaLock;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import tools.jackson.databind.json.JsonMapper;

/**
 * Collaudo della #401 per la user story #398 «Scambiare proposte di appuntamento prima della conferma»: endpoint HTTP
 * reali, login reale e PostgreSQL. Lo scenario nasce dal flusso dell'applicazione: la OPT titolare invia la richiesta,
 * il Banco la prende in carico, interpella l'erogatore, ne riceve la disponibilità e lo assegna.
 *
 * Ogni test verifica, oltre alla risposta, ciò che resta su PostgreSQL: le proposte, le notifiche all'altra parte e
 * lo stato della richiesta, che resta In programmazione fino alla conferma del Banco (#52).
 */
@IntegrazionePostgresql
@Tag("issue-401")
@DisplayName("#398 Proposte di appuntamento prima della conferma: integrazione su HTTP e PostgreSQL")
class ProposteAppuntamentoIntegrazioneTest {

    private static final String ORARI = "/api/richieste/{id}/proposte/orari";
    private static final String OFFERTA = "/api/catalogo/offerte-opt/misure/{id}";
    private static final String SERA = """
            {"tramiteProfessionista":false,"fasce":[{"giorno":5,"inizio":"21:45","fine":"23:00"}]}
            """;
    private static final String MARTEDI = """
            {"tramiteProfessionista":false,"fasce":[{"giorno":2,"inizio":"08:00","fine":"09:00"}]}
            """;
    private static final String DATA_ORA = "2030-03-14T10:30";
    private static final String CONTRO_DATA_ORA = "2030-03-15T15:00";
    /** {@link #DATA_ORA} come istante: a Roma, in marzo, è un'ora avanti. */
    private static final Instant ISTANTE = Instant.parse("2030-03-14T09:30:00Z");
    private static final String LUOGO = "Sede di prova, via Sintetica 1";
    private static final String ALTRO_LUOGO = "Centro civico di prova";
    private static final String PREFERENZE = "Preferibile la mattina, ingresso accessibile";
    private static final String CONFLITTO = "Il comando è in conflitto con i dati già registrati";
    private static final String DATI_DA_CONTROLLARE = "Controlla i campi della richiesta";
    private static final String PROPOSTA = "PROPOSTA_APPUNTAMENTO";
    private static final String ASSENSO = "PROPOSTA_ACCETTATA";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Account autenticati che non partecipano allo scambio della richiesta. */
    enum Terzo { OPT_TITOLARE, OPT_ESTRANEA, OPERATORE_ESTRANEO, EROGATRICE_DI_UN_ALTRA_RICHIESTA }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();

    private long misuraId;
    private UUID banco;
    private UUID secondoBanco;
    private UUID titolare;
    private UUID erogatrice;
    private UUID altraErogatrice;
    private UUID optEstranea;
    private UUID operatoreEstraneo;

    @BeforeEach
    void preparaAttori() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();

        misuraId = dati.misura("M01");
        banco = dati.banco("Banco di prova");
        secondoBanco = dati.banco("Secondo account del Banco");
        titolare = dati.opt("OPT titolare", "napoli");
        erogatrice = optErogatrice("OPT erogatrice");
        altraErogatrice = optErogatrice("OPT erogatrice di un'altra richiesta");
        optEstranea = dati.opt("OPT estranea", "napoli");
        operatoreEstraneo = dati.operatore("Operatore estraneo", "INTERNO_BANCO", "napoli", false);
    }

    @Test
    @Tag("task-659")
    @DisplayName("#659 · Solo il Banco e l'assegnataria vedono gli orari della misura della pratica")
    void orariDellaPratica() throws Exception {
        UUID id = richiestaInProgrammazione(erogatrice);
        come(banco).get(ORARI, id).andExpect(status().isOk()).andExpect(jsonPath("$", empty()));
        come(titolare).put(OFFERTA, SERA, misuraId).andExpect(status().isNoContent());
        come(erogatrice).put(OFFERTA, SERA, dati.misura("M02")).andExpect(status().isNoContent());
        come(erogatrice).put(OFFERTA, singola(false), misuraId).andExpect(status().isNoContent());
        for (UUID parte : List.of(banco, erogatrice)) {
            come(parte).get(ORARI, id).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].inizio").value("09:00"))
                .andExpect(jsonPath("$[1].inizio").value("14:00"))
                .andExpect(jsonPath("$[2].inizio").value("09:15"));
            come(parte).get("/richieste/{id}", id)
                .andExpect(content().string(containsString("data-orari-opt=\"true\"")));
        }
        for (UUID terzo : List.of(titolare, optEstranea, altraErogatrice, operatoreEstraneo)) {
            come(terzo).get(ORARI, id).andExpect(status().isForbidden());
        }
        come(erogatrice).delete(OFFERTA, misuraId).andExpect(status().isNoContent());
        come(banco).get(ORARI, id).andExpect(status().isNoContent());
        come(erogatrice).get(ORARI, id).andExpect(status().isNoContent());
        come(titolare).get(ORARI, id).andExpect(status().isForbidden());

        // Simula un cambio di assegnazione tra due letture della stessa pagina.
        jdbc.update("update richieste set erogatore_id = ? where id = ?", altraErogatrice, id);
        come(erogatrice).get(ORARI, id).andExpect(status().isForbidden());
        come(banco).get(ORARI, id).andExpect(status().isOk()).andExpect(jsonPath("$", empty()));
    }

    @Test
    @Tag("task-659")
    @DisplayName("#659 · Un cambio di orari non riscrive l'istante su cui le parti hanno già dato l'assenso")
    void orariIndipendentiDallAssenso() throws Exception {
        UUID id = richiestaInProgrammazione(erogatrice);
        come(erogatrice).put(OFFERTA, singola(false), misuraId).andExpect(status().isNoContent());
        proponi(banco, id, inPresenza(null)).andExpect(status().isOk());
        assenti(erogatrice, id, 1).andExpect(status().isOk());
        come(erogatrice).put(OFFERTA, SERA, misuraId).andExpect(status().isNoContent());
        come(banco).get(ORARI, id).andExpect(jsonPath("$[0].inizio").value("21:45"));
        come(banco).get("/api/richieste/{id}/proposte", id)
            .andExpect(jsonPath("$.proposte[0].stato").value("ACCETTATA"))
            .andExpect(jsonPath("$.proposte[0].dataOra").value(ISTANTE.toString()));
    }

    @Test
    @Tag("task-659")
    @DisplayName("#659 · Una pratica sull'altra misura dell'assegnataria riceve solo gli orari di quella misura")
    void orariDellAltraMisura() throws Exception {
        long m02 = dati.misura("M02");
        come(erogatrice).put(OFFERTA, singola(false), misuraId).andExpect(status().isNoContent());
        come(erogatrice).put(OFFERTA, SERA, m02).andExpect(status().isNoContent());
        come(altraErogatrice).put(OFFERTA, MARTEDI, m02).andExpect(status().isNoContent());
        UUID pratica = inProgrammazioneSulDatabase(m02, erogatrice);

        come(banco).get(ORARI, pratica).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].giorno").value(5))
            .andExpect(jsonPath("$[0].inizio").value("21:45"));
    }

    @Test
    @Tag("task-659")
    @DisplayName("#659 · Con un operatore assegnato la risposta è 204 per il Banco e per l'operatore")
    void orariConOperatoreAssegnato() throws Exception {
        UUID operatore = dati.operatore("Operatore assegnato", "INTERNO_BANCO", "napoli", false, misuraId);
        UUID pratica = inProgrammazioneSulDatabase(misuraId, operatore);

        come(banco).get(ORARI, pratica).andExpect(status().isNoContent()).andExpect(content().string(""));
        come(operatore).get(ORARI, pratica).andExpect(status().isNoContent());
    }

    @Test
    @Tag("task-659")
    @DisplayName("#659 · Prima dell'assegnazione e a pratica confermata la risposta è 204 anche se l'offerta ha orari")
    void orariSenzaTrattativaAperta() throws Exception {
        come(erogatrice).put(OFFERTA, singola(false), misuraId).andExpect(status().isNoContent());
        UUID presaInCarico = dati.richiesta(titolare, misuraId, "napoli", "PRESA_IN_CARICO",
            Instant.parse("2026-12-20T09:00:00Z"));
        UUID confermata = dati.appuntamento(titolare, misuraId, erogatrice, ISTANTE, "CONFERMATA");

        come(banco).get(ORARI, presaInCarico).andExpect(status().isNoContent());
        come(banco).get(ORARI, confermata).andExpect(status().isNoContent());
        come(erogatrice).get(ORARI, confermata).andExpect(status().isNoContent());
    }

    @Test
    @Tag("task-659")
    @DisplayName("#659 · Dopo ritiro e nuova dichiarazione si leggono gli orari correnti; pratica inesistente 404, senza sessione 401")
    void orariCorrentiERisorseMancanti() throws Exception {
        UUID pratica = richiestaInProgrammazione(erogatrice);
        come(erogatrice).put(OFFERTA, singola(false), misuraId).andExpect(status().isNoContent());
        come(erogatrice).delete(OFFERTA, misuraId).andExpect(status().isNoContent());
        come(erogatrice).put(OFFERTA, MARTEDI, misuraId).andExpect(status().isNoContent());

        come(banco).get(ORARI, pratica).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].giorno").value(2));
        come(banco).get(ORARI, UUID.randomUUID()).andExpect(status().isNotFound());
        mvc.perform(get(ORARI, pratica)).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ proposta iniziale

    @Test
    @Tag("task-665")
    @DisplayName("Due sessioni del Banco: l'altra pratica conta una sola volta tra proposte, conferma e annullamento")
    void caricoTraSessioni() throws Exception {
        UUID osservata = inviaEPrendiInCarico(misuraId);
        UUID altra = richiestaInProgrammazione(erogatrice);
        proponi(banco, altra, inPresenza(null)).andExpect(status().isOk());
        proponi(erogatrice, altra, inPresenza(1)).andExpect(status().isOk());
        verificaCarico(osservata, 0, 1);
        assenti(banco, altra, 2).andExpect(status().isOk());
        come(banco).post("/api/richieste/{id}/conferma", json(accordoInPresenza()), altra)
            .andExpect(status().isOk());
        verificaCarico(osservata, 1, 0);
        come(banco).post("/api/richieste/{id}/annullamento", json(Map.of("motivo", "Imprevisto di prova")), altra)
            .andExpect(status().isOk());
        verificaCarico(osservata, 0, 0);
        assertThat(dati.contatti(osservata)).isZero();
    }

    private void verificaCarico(UUID osservata, int confermati, int daFissare) throws Exception {
        String candidato = "$[?(@.erogatore.accountId == '" + erogatrice + "')]";
        come(secondoBanco).get("/api/richieste/{id}/candidati", osservata)
            .andExpect(status().isOk())
            .andExpect(jsonPath(candidato + ".caricoAppuntamenti", contains(confermati)))
            .andExpect(jsonPath(candidato + ".praticheDaFissare", contains(daFissare)));
    }

    @Test
    @DisplayName("Dopo l'assegnazione il Banco propone: la proposta è corrente, l'erogatore è avvisato e può rispondere")
    void ilBancoInviaLaPrimaProposta() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);
        come(banco).get("/api/richieste/{id}/proposte", richiestaId)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.parte").value("BANCO"))
            .andExpect(jsonPath("$.aperta").value(true))
            .andExpect(jsonPath("$.modalita").value("IN_PRESENZA"))
            .andExpect(jsonPath("$.revisione").value(0))
            .andExpect(jsonPath("$.proposte", empty()))
            .andExpect(jsonPath("$.azioni", containsInAnyOrder("PROPONI")));
        come(erogatrice).get("/api/richieste/{id}/proposte", richiestaId)
            .andExpect(jsonPath("$.parte").value("EROGATORE"))
            .andExpect(jsonPath("$.azioni", empty()));

        proponi(banco, richiestaId, inPresenza(null))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.revisione").value(1))
            .andExpect(jsonPath("$.proposte.length()").value(1))
            .andExpect(jsonPath("$.proposte[0].numero").value(1))
            .andExpect(jsonPath("$.proposte[0].autore").value("BANCO"))
            .andExpect(jsonPath("$.proposte[0].modalita").value("IN_PRESENZA"))
            .andExpect(jsonPath("$.proposte[0].dataOra").value("2030-03-14T09:30:00Z"))
            .andExpect(jsonPath("$.proposte[0].luogo").value(LUOGO))
            .andExpect(jsonPath("$.proposte[0].preferenze").value(PREFERENZE))
            .andExpect(jsonPath("$.proposte[0].stato").value("IN_ATTESA"))
            .andExpect(jsonPath("$.proposte[0].autoreId").doesNotExist());

        come(erogatrice).get("/api/richieste/{id}/proposte", richiestaId)
            .andExpect(jsonPath("$.proposte[0].stato").value("IN_ATTESA"))
            .andExpect(jsonPath("$.azioni", containsInAnyOrder("PROPONI", "ASSENTI")));
        assertSoftly(softly -> {
            softly.assertThat(dati.stato(richiestaId)).isEqualTo("IN_PROGRAMMAZIONE");
            softly.assertThat(notifiche(richiestaId, PROPOSTA, erogatrice))
                .as("notifiche %s per erogatrice", PROPOSTA).isEqualTo(1);
            softly.assertThat(notifiche(richiestaId, PROPOSTA, banco))
                .as("notifiche %s per banco", PROPOSTA).isEqualTo(0);
            softly.assertThat(appuntamenti(richiestaId, PROPOSTA, erogatrice))
                .as("data proposta nella notifica, per l'avviso sul telefono").containsExactly(ISTANTE);
            softly.assertThat(operazioniRegistrate("RICHIESTA_PROPOSTA", richiestaId))
                .as("operazioni RICHIESTA_PROPOSTA registrate").isEqualTo(1);
        });
    }

    @Test
    @DisplayName("La prima proposta spetta al Banco: quella dell'erogatore riceve 409 e non lascia scritture")
    void laPrimaPropostaSpettaAlBanco() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);

        assertConflitto(proponi(erogatrice, richiestaId, inPresenza(null)));

        assertThat(proposteRegistrate(richiestaId)).as("proposte registrate").isEqualTo(0);
        assertThat(notifiche(richiestaId, PROPOSTA, banco)).as("notifiche %s per banco", PROPOSTA).isEqualTo(0);
    }

    @Test
    @DisplayName("Prima dell'assegnazione non si scambiano proposte")
    void primaDellAssegnazioneNonSiPropone() throws Exception {
        UUID richiestaId = inviaEPrendiInCarico(misuraId);

        come(banco).get("/api/richieste/{id}/proposte", richiestaId)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.aperta").value(false))
            .andExpect(jsonPath("$.azioni", empty()));
        assertConflitto(proponi(banco, richiestaId, inPresenza(null)));
    }

    // ------------------------------------------------------------------ controproposta e assenso

    @Test
    @DisplayName("La controproposta sostituisce quella corrente, che resta superata, e avvisa ogni account del Banco")
    void laControPropostaSostituisceQuellaCorrente() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);
        proponi(banco, richiestaId, inPresenza(null)).andExpect(status().isOk());

        Map<String, Object> contro = inPresenza(1);
        contro.put("dataOra", CONTRO_DATA_ORA);
        contro.put("luogo", ALTRO_LUOGO);
        contro.remove("preferenze");
        proponi(erogatrice, richiestaId, contro)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.proposte.length()").value(2))
            .andExpect(jsonPath("$.proposte[0].numero").value(2))
            .andExpect(jsonPath("$.proposte[0].autore").value("EROGATORE"))
            .andExpect(jsonPath("$.proposte[0].luogo").value(ALTRO_LUOGO))
            .andExpect(jsonPath("$.proposte[0].stato").value("IN_ATTESA"))
            .andExpect(jsonPath("$.proposte[0].preferenze").doesNotExist())
            .andExpect(jsonPath("$.proposte[1].numero").value(1))
            .andExpect(jsonPath("$.proposte[1].stato").value("SUPERATA"))
            .andExpect(jsonPath("$.azioni", containsInAnyOrder("PROPONI")));

        come(banco).get("/api/richieste/{id}/proposte", richiestaId)
            .andExpect(jsonPath("$.azioni", containsInAnyOrder("PROPONI", "ASSENTI")));
        assertSoftly(softly -> {
            softly.assertThat(proposteCorrenti(richiestaId)).as("proposte correnti").isEqualTo(1);
            softly.assertThat(notifiche(richiestaId, PROPOSTA, banco))
                .as("notifiche %s per banco", PROPOSTA).isEqualTo(1);
            softly.assertThat(notifiche(richiestaId, PROPOSTA, secondoBanco))
                .as("notifiche %s per secondoBanco", PROPOSTA).isEqualTo(1);
            softly.assertThat(notifiche(richiestaId, PROPOSTA, erogatrice))
                .as("notifiche %s per erogatrice", PROPOSTA).isEqualTo(1);
            softly.assertThat(appuntamenti(richiestaId, PROPOSTA, banco))
                .as("la notifica al Banco porta la data della controproposta")
                .containsExactly(Instant.parse("2030-03-15T14:00:00Z"));
            softly.assertThat(dati.stato(richiestaId)).isEqualTo("IN_PROGRAMMAZIONE");
        });
    }

    @Test
    @DisplayName("L'assenso dell'erogatore non conferma: la richiesta resta In programmazione e il Banco è avvisato")
    void lAssensoNonConfermaLAccordo() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);
        proponi(banco, richiestaId, inPresenza(null)).andExpect(status().isOk());

        assenti(erogatrice, richiestaId, 1)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.revisione").value(2))
            .andExpect(jsonPath("$.proposte[0].stato").value("ACCETTATA"))
            .andExpect(jsonPath("$.proposte[0].accettataIl").isNotEmpty())
            .andExpect(jsonPath("$.azioni", containsInAnyOrder("PROPONI")));
        // un assenso ripetuto, per esempio dopo un errore di rete, non cambia nulla
        assenti(erogatrice, richiestaId, 1).andExpect(status().isOk());

        come(banco).get("/api/richieste/{id}/proposte", richiestaId)
            .andExpect(jsonPath("$.proposte[0].stato").value("ACCETTATA"))
            .andExpect(jsonPath("$.azioni", containsInAnyOrder("PROPONI")));
        come(banco).get("/api/richieste/{id}", richiestaId)
            .andExpect(jsonPath("$.richiesta.stato").value("IN_PROGRAMMAZIONE"))
            .andExpect(jsonPath("$.accordo").doesNotExist());
        assertSoftly(softly -> {
            softly.assertThat(notifiche(richiestaId, ASSENSO, banco))
                .as("notifiche %s per banco", ASSENSO).isEqualTo(1);
            softly.assertThat(notifiche(richiestaId, ASSENSO, secondoBanco))
                .as("notifiche %s per secondoBanco", ASSENSO).isEqualTo(1);
            softly.assertThat(notifiche(richiestaId, ASSENSO, erogatrice))
                .as("notifiche %s per erogatrice", ASSENSO).isEqualTo(0);
            softly.assertThat(appuntamenti(richiestaId, ASSENSO, banco))
                .as("data accettata nella notifica").containsExactly(ISTANTE);
            softly.assertThat(operazioniRegistrate("RICHIESTA_ASSENSO_PROPOSTA", richiestaId))
                .as("operazioni RICHIESTA_ASSENSO_PROPOSTA registrate").isEqualTo(2);
        });
    }

    @Test
    @DisplayName("Il Banco assente alla controproposta dell'erogatore, che riceve la notifica")
    void ilBancoAssenteAllaControProposta() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);
        proponi(banco, richiestaId, inPresenza(null)).andExpect(status().isOk());
        proponi(erogatrice, richiestaId, inPresenza(1)).andExpect(status().isOk());

        assenti(banco, richiestaId, 2)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.proposte[0].stato").value("ACCETTATA"));

        assertThat(notifiche(richiestaId, ASSENSO, erogatrice)).as("notifiche %s per erogatrice", ASSENSO).isEqualTo(1);
        assertThat(notifiche(richiestaId, ASSENSO, banco)).as("notifiche %s per banco", ASSENSO).isEqualTo(0);
    }

    @Test
    @DisplayName("Chi ha inviato la proposta non può assentire alla propria")
    void lAutoreNonAssenteAllaPropria() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);
        proponi(banco, richiestaId, inPresenza(null)).andExpect(status().isOk());

        assertConflitto(assenti(banco, richiestaId, 1));

        assertThat(proposteAccettate(richiestaId)).as("proposte accettate").isEqualTo(0);
    }

    @Test
    @DisplayName("Una proposta superata non è più accettabile né modificabile")
    void unaPropostaSuperataNonSiAccettaNeSiModifica() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);
        proponi(banco, richiestaId, inPresenza(null)).andExpect(status().isOk());
        proponi(erogatrice, richiestaId, inPresenza(1)).andExpect(status().isOk());

        assertConflitto(assenti(erogatrice, richiestaId, 1));
        assertConflitto(assenti(banco, richiestaId, 1));
        // chi risponde alla proposta superata trova lo scambio cambiato
        assertConflitto(proponi(banco, richiestaId, inPresenza(1)));
        assertConflitto(assenti(banco, richiestaId, 7));

        assertSoftly(softly -> {
            softly.assertThat(proposteRegistrate(richiestaId)).as("proposte registrate").isEqualTo(2);
            softly.assertThat(proposteCorrenti(richiestaId)).as("proposte correnti").isEqualTo(1);
            softly.assertThat(proposteAccettate(richiestaId)).as("proposte accettate").isEqualTo(0);
        });
    }

    @Test
    @DisplayName("Una vista che non ha visto l'assenso riceve 409: l'accordo accettato resta finché non si rilegge")
    void unaVistaSenzaLAssensoNonSostituisceLaccordo() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);
        proponi(banco, richiestaId, inPresenza(null)).andExpect(status().isOk());
        // Banco ed erogatore hanno letto la proposta 1 in attesa (revisione 1); poi l'erogatore assente.
        assenti(erogatrice, richiestaId, 1).andExpect(status().isOk());

        assertConflitto(proponi(banco, richiestaId, inPresenza(1)));
        assertConflitto(proponi(erogatrice, richiestaId, inPresenza(1)));

        come(banco).get("/api/richieste/{id}/proposte", richiestaId)
            .andExpect(jsonPath("$.revisione").value(2))
            .andExpect(jsonPath("$.proposte.length()").value(1))
            .andExpect(jsonPath("$.proposte[0].stato").value("ACCETTATA"));
        assertSoftly(softly -> {
            softly.assertThat(proposteRegistrate(richiestaId)).as("proposte registrate").isEqualTo(1);
            softly.assertThat(proposteAccettate(richiestaId)).as("proposte accettate").isEqualTo(1);
            softly.assertThat(notifiche(richiestaId, PROPOSTA, erogatrice))
                .as("notifiche %s per erogatrice", PROPOSTA).isEqualTo(1);
        });
    }

    @Test
    @DisplayName("Una nuova proposta dopo l'assenso la sostituisce: i dettagli cambiano prima della conferma")
    void dopoLAssensoSiPuoAncoraCambiare() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);
        proponi(banco, richiestaId, inPresenza(null)).andExpect(status().isOk());
        assenti(erogatrice, richiestaId, 1).andExpect(status().isOk());

        // dopo la rilettura il Banco rimanda la revisione con l'assenso e propone nuovi dettagli
        proponi(banco, richiestaId, inPresenza(2))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.revisione").value(3))
            .andExpect(jsonPath("$.proposte[0].numero").value(2))
            .andExpect(jsonPath("$.proposte[0].stato").value("IN_ATTESA"))
            .andExpect(jsonPath("$.proposte[1].stato").value("SUPERATA"))
            .andExpect(jsonPath("$.proposte[1].accettataIl").isNotEmpty());
    }

    @Test
    @DisplayName("Risposte contemporanee alla stessa proposta: ne vale una, le altre ricevono 409")
    void risposteContemporanee() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);
        proponi(banco, richiestaId, inPresenza(null)).andExpect(status().isOk());
        String risposta = json(inPresenza(1));
        List<SessioneDiProva> sessioniConcorrenti = List.of(come(banco), come(erogatrice), accesso.accedi(erogatrice));
        List<Callable<MvcResult>> comandi = sessioniConcorrenti.stream()
            .<Callable<MvcResult>>map(sessione -> () -> sessione
                .post("/api/richieste/{id}/proposte", risposta, richiestaId).andReturn())
            .toList();

        List<MvcResult> esiti = inviaInsiemeDietroIlLock(richiestaId, comandi);

        assertThat(esiti.stream().filter(esito -> esito.getResponse().getStatus() == 200).count())
            .as("una sola risposta sostituisce la proposta corrente").isEqualTo(1);
        assertThat(esiti.stream().filter(esito -> esito.getResponse().getStatus() == 409).count())
            .as("le altre trovano la proposta corrente già cambiata").isEqualTo(2);
        assertThat(proposteRegistrate(richiestaId)).as("proposte registrate").isEqualTo(2);
        assertThat(proposteCorrenti(richiestaId)).as("proposte correnti").isEqualTo(1);
    }

    // ------------------------------------------------------------------ modalità e dati

    @Test
    @DisplayName("Su un'assegnazione locale il remoto non è selezionabile")
    void ilRemotoNonValeSuUnAssegnazioneLocale() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);

        assertDatiDaControllare(proponi(banco, richiestaId, aDistanza(null)), "modalita");

        assertThat(proposteRegistrate(richiestaId)).as("proposte registrate").isEqualTo(0);
    }

    @Test
    @DisplayName("Con il Centro PICUS a distanza si propone solo il remoto, senza luogo")
    void conIlCentroPicusADistanzaSiProponeIlRemoto() throws Exception {
        long misuraRemota = dati.misura("M04");
        dati.abilitaADistanza(misuraRemota);
        UUID centroPicus = dati.operatore("Centro PICUS", "INTERNO_BANCO", DatiSintetici.COMUNE_LONTANO, true,
            misuraRemota);
        UUID richiestaId = inviaEPrendiInCarico(misuraRemota);
        assegna(richiestaId, centroPicus, "CENTRO_PICUS_A_DISTANZA");
        come(banco).get(ORARI, richiestaId).andExpect(status().isNoContent());
        come(centroPicus).get(ORARI, richiestaId).andExpect(status().isNoContent());

        come(banco).get("/api/richieste/{id}/proposte", richiestaId)
            .andExpect(jsonPath("$.modalita").value("A_DISTANZA"));
        assertDatiDaControllare(proponi(banco, richiestaId, inPresenza(null)), "modalita");
        Map<String, Object> conLuogo = aDistanza(null);
        conLuogo.put("luogo", LUOGO);
        assertDatiDaControllare(proponi(banco, richiestaId, conLuogo), "luogo");

        proponi(banco, richiestaId, aDistanza(null))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.proposte[0].modalita").value("A_DISTANZA"))
            .andExpect(jsonPath("$.proposte[0].luogo").doesNotExist());
        assenti(centroPicus, richiestaId, 1).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Se la misura perde l'abilitazione al remoto, la proposta a distanza riceve 409")
    void laMisuraNonPiuAbilitataAlRemoto() throws Exception {
        long misuraRemota = dati.misura("M04");
        dati.abilitaADistanza(misuraRemota);
        UUID centroPicus = dati.operatore("Centro PICUS", "INTERNO_BANCO", DatiSintetici.COMUNE_LONTANO, true,
            misuraRemota);
        UUID richiestaId = inviaEPrendiInCarico(misuraRemota);
        assegna(richiestaId, centroPicus, "CENTRO_PICUS_A_DISTANZA");
        jdbc.update("update catalogo_misure set erogabile_a_distanza = false where id = ?", misuraRemota);

        assertConflitto(proponi(banco, richiestaId, aDistanza(null)));
        assertConflitto(proponi(banco, richiestaId,
            con(aDistanza(null), "preferenze", "Collegarsi dieci minuti prima")));

        assertThat(proposteRegistrate(richiestaId)).as("proposte registrate").isEqualTo(0);
    }

    static Stream<Arguments> proposteNonValide() {
        return Stream.of(
            Arguments.of("senza data e ora", senza(inPresenza(null), "dataOra"), "dataOra"),
            Arguments.of("con una data già passata", con(inPresenza(null), "dataOra", "2020-03-14T10:30"),
                "dataOra"),
            Arguments.of("con una data illeggibile", con(inPresenza(null), "dataOra", "domani"), "dataOra"),
            Arguments.of("senza luogo in presenza", senza(inPresenza(null), "luogo"), "luogo"),
            Arguments.of("con un luogo troppo lungo", con(inPresenza(null), "luogo", "x".repeat(501)), "luogo"),
            Arguments.of("senza modalità", senza(inPresenza(null), "modalita"), "modalita"),
            Arguments.of("con preferenze troppo lunghe", con(inPresenza(null), "preferenze", "y".repeat(501)),
                "preferenze"));
    }

    @ParameterizedTest(name = "Proposta {0}: 400 su «{2}» senza scritture")
    @MethodSource("proposteNonValide")
    void proposteNonValideNonSiRegistrano(String caso, Map<String, Object> corpo, String campo) throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);

        assertDatiDaControllare(proponi(banco, richiestaId, corpo), campo);

        assertThat(proposteRegistrate(richiestaId)).as("proposte registrate").isEqualTo(0);
    }

    @ParameterizedTest(name = "Preferenze {0}: salvate con il segnaposto «{2}»")
    @MethodSource("preferenzeConIdentificativi")
    void identificativiNellePreferenzeOscurati(String caso, String preferenze, String segnaposto) throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);

        proponi(banco, richiestaId, con(inPresenza(null), "preferenze", preferenze))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.proposte[0].preferenze", containsString(segnaposto)));

        assertThat(jdbc.queryForObject("select preferenze from richieste_proposte where richiesta_id = ?",
            String.class, richiestaId)).contains(segnaposto).doesNotContain(preferenze.substring(
            preferenze.lastIndexOf(' ') + 1));
    }

    /** Con l'oscuramento attivo, come nei test, gli identificativi diventano segnaposto invece di un rifiuto. */
    static Stream<Arguments> preferenzeConIdentificativi() {
        return Stream.of(
            Arguments.of("con un'email", "Scrivere a mario.rossi@example.org", "[Email 1]"),
            Arguments.of("con un telefono", "Chiamare il 3331234567", "[Telefono 1]"),
            Arguments.of("con un codice fiscale", "Assistito RSSMRA80A01F839X", "[Codice fiscale 1]"));
    }

    @Test
    @DisplayName("Campi estranei e numeri scritti come testo ricevono 400 di formato")
    void formatoDelCorpo() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);

        proponi(banco, richiestaId, con(inPresenza(null), "telefono", "081 000 0000"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi", hasKey("proposta")));
        proponi(banco, richiestaId, con(inPresenza(null), "revisione", "uno"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi", hasKey("revisione")));

        assertThat(proposteRegistrate(richiestaId)).as("proposte registrate").isEqualTo(0);
    }

    // ------------------------------------------------------------------ accessi e conferma separata

    @ParameterizedTest(name = "{0}: non vede né modifica lo scambio (403)")
    @EnumSource(Terzo.class)
    void iTerziNonPartecipano(Terzo terzo) throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);
        richiestaInProgrammazione(altraErogatrice);
        proponi(banco, richiestaId, inPresenza(null)).andExpect(status().isOk());
        UUID account = switch (terzo) {
            case OPT_TITOLARE -> titolare;
            case OPT_ESTRANEA -> optEstranea;
            case OPERATORE_ESTRANEO -> operatoreEstraneo;
            case EROGATRICE_DI_UN_ALTRA_RICHIESTA -> altraErogatrice;
        };

        come(account).get("/api/richieste/{id}/proposte", richiestaId).andExpect(status().isForbidden());
        proponi(account, richiestaId, inPresenza(1)).andExpect(status().isForbidden());
        assenti(account, richiestaId, 1).andExpect(status().isForbidden());

        assertThat(proposteRegistrate(richiestaId)).as("proposte registrate").isEqualTo(1);
        assertThat(proposteAccettate(richiestaId)).as("proposte accettate").isEqualTo(0);
    }

    @Test
    @DisplayName("Solo il Banco conferma l'accordo; dopo la conferma lo scambio è chiuso e resta consultabile")
    void soloIlBancoConfermaEPoiLoScambioSiChiude() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);
        proponi(banco, richiestaId, inPresenza(null)).andExpect(status().isOk());
        assenti(erogatrice, richiestaId, 1).andExpect(status().isOk());

        come(erogatrice).post("/api/richieste/{id}/conferma", json(accordoInPresenza()), richiestaId)
            .andExpect(status().isForbidden());
        come(banco).post("/api/richieste/{id}/conferma", json(accordoInPresenza()), richiestaId)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.richiesta.stato").value("CONFERMATA"));
        assertThat(appuntamenti(richiestaId, "ACCORDO_CONFERMATO", titolare))
            .as("data concordata nella notifica alla OPT titolare").containsExactly(ISTANTE);
        assertThat(appuntamenti(richiestaId, "ACCORDO_CONFERMATO", erogatrice))
            .as("data concordata nella notifica all'erogatrice").containsExactly(ISTANTE);

        come(erogatrice).get("/api/richieste/{id}/proposte", richiestaId)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.aperta").value(false))
            .andExpect(jsonPath("$.modalita").doesNotExist())
            .andExpect(jsonPath("$.azioni", empty()))
            .andExpect(jsonPath("$.proposte[0].stato").value("ACCETTATA"));
        // anche con la revisione aggiornata: dopo la conferma lo scambio è chiuso
        assertConflitto(proponi(banco, richiestaId, inPresenza(2)));
        assertConflitto(proponi(erogatrice, richiestaId, inPresenza(2)));
    }

    @Test
    @DisplayName("Una richiesta inesistente riceve 404")
    void richiestaInesistente() throws Exception {
        UUID sconosciuta = UUID.randomUUID();

        come(banco).get("/api/richieste/{id}/proposte", sconosciuta).andExpect(status().isNotFound());
        proponi(banco, sconosciuta, inPresenza(null)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("La pagina della richiesta mostra la sezione al Banco e all'erogatore, non alla OPT titolare")
    void laSezioneComparePerLeSoleParti() throws Exception {
        UUID richiestaId = richiestaInProgrammazione(erogatrice);

        for (UUID parte : List.of(banco, erogatrice)) {
            come(parte).get("/richieste/{id}", richiestaId)
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"proposte-appuntamento\"")));
        }
        come(titolare).get("/richieste/{id}", richiestaId)
            .andExpect(status().isOk())
            .andExpect(content().string(not(containsString("id=\"proposte-appuntamento\""))));
    }

    // ------------------------------------------------------------------ passi del flusso

    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }

    private UUID optErogatrice(String nome) {
        UUID opt = dati.opt(nome, "napoli");
        dati.offerta(opt, misuraId);
        return opt;
    }

    private UUID inviaEPrendiInCarico(long misura) throws Exception {
        String invio = json(Map.of("misuraId", misura, "tipoDestinatario", "PERSONA", "comuneCodice", "napoli",
            "description", "Descrizione di prova"));
        String creata = come(titolare).post("/api/richieste", invio)
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        UUID id = UUID.fromString(JsonPath.read(creata, "$.id"));
        come(banco).post("/api/richieste/{id}/presa-in-carico", null, id).andExpect(status().isOk());
        return id;
    }

    private void assegna(UUID richiesta, UUID erogatore, String ambito) throws Exception {
        String creato = come(banco)
            .post("/api/richieste/{id}/contatti",
                json(Map.of("erogatoreId", erogatore.toString(), "ambito", ambito)), richiesta)
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        UUID contatto = UUID.fromString(JsonPath.read(creato, "$.id"));
        come(erogatore).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": true}", contatto)
            .andExpect(status().isOk());
        come(banco).post("/api/contatti-disponibilita/{id}/assegnazione", null, contatto)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stato").value("IN_PROGRAMMAZIONE"));
    }

    /** Pratica della OPT titolare già assegnata all'erogatore, scritta sul database come dopo l'assegnazione. */
    private UUID inProgrammazioneSulDatabase(long misura, UUID erogatore) {
        UUID id = dati.richiesta(titolare, misura, "napoli", "IN_PROGRAMMAZIONE", Instant.parse("2026-12-20T09:00:00Z"));
        jdbc.update("update richieste set erogatore_id = ?, erogatore_ambito = 'STESSO_COMUNE' where id = ?",
            erogatore, id);
        return id;
    }

    private UUID richiestaInProgrammazione(UUID erogatore) throws Exception {
        UUID richiestaId = inviaEPrendiInCarico(misuraId);
        assegna(richiestaId, erogatore, "STESSO_COMUNE");
        return richiestaId;
    }

    private ResultActions proponi(UUID account, UUID richiestaId, Map<String, Object> corpo) throws Exception {
        return come(account).post("/api/richieste/{id}/proposte", json(corpo), richiestaId);
    }

    private ResultActions assenti(UUID account, UUID richiestaId, int numero) throws Exception {
        return come(account).post("/api/richieste/{id}/proposte/{numero}/assenso", null, richiestaId, numero);
    }

    /**
     * Blocca la richiesta da un'altra connessione, invia i comandi insieme, attende che tutti siano fermi sul lock e
     * lo rilascia: i comandi trovano la richiesta uno dopo l'altro.
     */
    private List<MvcResult> inviaInsiemeDietroIlLock(UUID richiestaId, List<Callable<MvcResult>> comandi)
        throws Exception {
        ExecutorService esecutore = Executors.newFixedThreadPool(comandi.size());
        try (Connection blocco = dataSource.getConnection()) {
            blocco.setAutoCommit(false);
            int processo;
            try (Statement istruzione = blocco.createStatement();
                 ResultSet riga = istruzione.executeQuery("select pg_backend_pid()")) {
                riga.next();
                processo = riga.getInt(1);
            }
            try (PreparedStatement lock = blocco.prepareStatement("select id from richieste where id = ? for update")) {
                lock.setObject(1, richiestaId);
                lock.executeQuery().close();
            }
            List<Future<MvcResult>> inCorso = new ArrayList<>();
            for (Callable<MvcResult> comando : comandi) {
                inCorso.add(esecutore.submit(comando));
            }
            AttesaLock.attendiInCoda(jdbc, processo, comandi.size(), "comandi sul lock della richiesta");
            blocco.commit();
            List<MvcResult> esiti = new ArrayList<>();
            for (Future<MvcResult> comando : inCorso) {
                esiti.add(comando.get(30, TimeUnit.SECONDS));
            }
            return esiti;
        } finally {
            esecutore.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ corpi JSON

    /** Corpo in presenza; {@code revisione} è quella letta dallo scambio, assente prima della prima proposta. */
    private static Map<String, Object> inPresenza(Integer revisione) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        if (revisione != null) {
            corpo.put("revisione", revisione);
        }
        corpo.put("modalita", "IN_PRESENZA");
        corpo.put("dataOra", DATA_ORA);
        corpo.put("luogo", LUOGO);
        corpo.put("preferenze", PREFERENZE);
        return corpo;
    }

    private static Map<String, Object> aDistanza(Integer revisione) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        if (revisione != null) {
            corpo.put("revisione", revisione);
        }
        corpo.put("modalita", "A_DISTANZA");
        corpo.put("dataOra", DATA_ORA);
        return corpo;
    }

    private static Map<String, Object> accordoInPresenza() {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("modalita", "IN_PRESENZA");
        corpo.put("dataOra", DATA_ORA);
        corpo.put("luogo", LUOGO);
        corpo.put("nomeReferente", "Referente");
        corpo.put("cognomeReferente", "Sintetico");
        corpo.put("telefonoReferente", "+39 081 000 0000");
        return corpo;
    }

    private static Map<String, Object> senza(Map<String, Object> corpo, String campo) {
        Map<String, Object> copia = new LinkedHashMap<>(corpo);
        copia.remove(campo);
        return copia;
    }

    private static Map<String, Object> con(Map<String, Object> corpo, String campo, Object valore) {
        Map<String, Object> copia = new LinkedHashMap<>(corpo);
        copia.put(campo, valore);
        return copia;
    }

    private static String json(Map<String, ?> campi) {
        return JSON.writeValueAsString(campi);
    }

    // ------------------------------------------------------------------ verifiche

    private static void assertConflitto(ResultActions risposta) throws Exception {
        ClientHttp.assertErrorePubblico(risposta.andReturn().getResponse(), 409, "CONFLICT", CONFLITTO);
    }

    private static void assertDatiDaControllare(ResultActions risposta, String campo) throws Exception {
        risposta.andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.messaggio").value(DATI_DA_CONTROLLARE))
            .andExpect(jsonPath("$.campi", hasKey(campo)));
    }

    private int proposteRegistrate(UUID richiestaId) {
        return jdbc.queryForObject("select count(*) from richieste_proposte where richiesta_id = ?", Integer.class,
            richiestaId);
    }

    private int proposteCorrenti(UUID richiestaId) {
        return jdbc.queryForObject("""
                select count(*) from richieste_proposte where richiesta_id = ? and superata_il is null
                """, Integer.class, richiestaId);
    }

    private int proposteAccettate(UUID richiestaId) {
        return jdbc.queryForObject("""
                select count(*) from richieste_proposte where richiesta_id = ? and accettata_il is not null
                """, Integer.class, richiestaId);
    }

    private int notifiche(UUID richiestaId, String tipo, UUID destinatario) {
        return jdbc.queryForObject("""
                select count(*) from comunicazioni_avvisi_operativi
                where richiesta_id = ? and tipo = ? and destinatario_id = ?
                """, Integer.class, richiestaId, tipo, destinatario);
    }

    /** {@return date degli appuntamenti conservate nelle notifiche, che l'avviso sul telefono mostra} */
    private List<Instant> appuntamenti(UUID richiestaId, String tipo, UUID destinatario) {
        return jdbc.queryForList("""
                select appuntamento_il from comunicazioni_avvisi_operativi
                where richiesta_id = ? and tipo = ? and destinatario_id = ?
                """, OffsetDateTime.class, richiestaId, tipo, destinatario).stream()
            .map(OffsetDateTime::toInstant).toList();
    }

    private int operazioniRegistrate(String operazione, UUID richiestaId) {
        return jdbc.queryForObject("""
                select count(*) from registro_operazioni where operazione = ? and risorsa = ? and esito = 'RIUSCITA'
                """, Integer.class, operazione, richiestaId.toString());
    }
}
