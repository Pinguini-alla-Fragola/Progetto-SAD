package it.unina.picus.richieste.web;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calendario degli appuntamenti di operatori e OPT: endpoint HTTP reale, login reale e PostgreSQL. Gli appuntamenti
 * confermati nascono con dati sintetici quando conta solo la data, dal flusso dell'applicazione quando contano le
 * proposte e la conferma del Banco.
 */
@IntegrazionePostgresql
@DisplayName("Calendario degli appuntamenti di operatori e OPT: integrazione su HTTP e PostgreSQL")
class CalendarioAppuntamentiIntegrazioneTest {

    private static final String CALENDARIO = "/api/richieste/appuntamenti";
    private static final String MARZO = CALENDARIO + "?dal=2030-03-01&al=2030-03-31";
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

    private long accoglienza;
    private long orientamento;
    private UUID banco;
    private UUID aurora;
    private UUID borea;
    private UUID erogatrice;
    private UUID operatore;
    private UUID altroOperatore;

    @BeforeEach
    void preparaAttori() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();

        accoglienza = dati.misura("M01");
        orientamento = dati.misura("M02");
        banco = dati.banco("Banco di prova");
        aurora = dati.opt("OPT Aurora", "napoli");
        borea = dati.opt("OPT Borea", "napoli");
        erogatrice = dati.opt("OPT erogatrice", "napoli");
        dati.offerta(erogatrice, accoglienza);
        operatore = dati.operatore("Operatore di prova", "INTERNO_BANCO", "napoli", false);
        altroOperatore = dati.operatore("Altro operatore", "INTERNO_BANCO", "napoli", false);
    }

    // ------------------------------------------------------------------ chi vede cosa

    @Test
    @DisplayName("L'operatore vede i suoi appuntamenti confermati del periodo, in ordine, senza dati degli assistiti")
    void operatoreVedeISuoiConfermati() throws Exception {
        UUID secondo = dati.appuntamento(aurora, orientamento, operatore, Instant.parse("2030-03-20T09:00:00Z"),
                "CONFERMATA");
        UUID primo = dati.appuntamento(borea, accoglienza, operatore, Instant.parse("2030-03-05T14:30:00Z"),
                "CONFERMATA");
        dati.appuntamento(aurora, accoglienza, operatore, Instant.parse("2030-04-02T09:00:00Z"), "CONFERMATA");
        dati.appuntamento(aurora, accoglienza, operatore, Instant.parse("2030-03-10T09:00:00Z"), "ANNULLATA");
        dati.appuntamento(aurora, accoglienza, altroOperatore, Instant.parse("2030-03-11T09:00:00Z"), "CONFERMATA");

        come(operatore).get(MARZO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].richiestaId", contains(primo.toString(), secondo.toString())))
                .andExpect(jsonPath("$[0].ruolo").value("EROGATORE"))
                .andExpect(jsonPath("$[0].stato").value("CONFERMATO"))
                .andExpect(jsonPath("$[0].dataOra").value("2030-03-05T14:30:00Z"))
                .andExpect(jsonPath("$[0].modalita").value("IN_PRESENZA"))
                .andExpect(jsonPath("$[0].misura").value("Accoglienza e ascolto"))
                .andExpect(jsonPath("$[0].tipoDestinatario").value("PERSONA"))
                .andExpect(jsonPath("$[0].comune").value("Napoli"))
                .andExpect(jsonPath("$[0].luogo").value("Sede di esempio"))
                .andExpect(jsonPath("$[0].erogatore").doesNotExist())
                .andExpect(jsonPath("$[0].referente").doesNotExist())
                .andExpect(content().string(not(containsString("Descrizione sintetica riservata"))))
                .andExpect(content().string(not(containsString(aurora.toString()))));
    }

    @Test
    @DisplayName("La OPT vede quelli che eroga e quelli delle richieste che ha inviato, con erogatore e referente")
    void optVedeDaErogareERichiesteInviate() throws Exception {
        UUID inviata = dati.appuntamento(aurora, accoglienza, operatore, Instant.parse("2030-03-12T09:00:00Z"),
                "CONFERMATA");
        UUID daErogare = dati.appuntamento(borea, accoglienza, aurora, Instant.parse("2030-03-13T09:00:00Z"),
                "CONFERMATA");
        dati.appuntamento(borea, accoglienza, operatore, Instant.parse("2030-03-14T09:00:00Z"), "CONFERMATA");

        come(aurora).get(MARZO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].richiestaId").value(inviata.toString()))
                .andExpect(jsonPath("$[0].ruolo").value("RICHIEDENTE"))
                .andExpect(jsonPath("$[0].erogatore.nome").value("Operatore di prova"))
                .andExpect(jsonPath("$[0].erogatore.ruolo").value("OPERATORE"))
                .andExpect(jsonPath("$[0].referente.nome").value("Nome"))
                .andExpect(jsonPath("$[0].referente.cognome").value("Cognome"))
                .andExpect(jsonPath("$[0].referente.telefono").value("+39 000 0000000"))
                .andExpect(jsonPath("$[1].richiestaId").value(daErogare.toString()))
                .andExpect(jsonPath("$[1].ruolo").value("EROGATORE"))
                .andExpect(jsonPath("$[1].erogatore").doesNotExist())
                .andExpect(jsonPath("$[1].referente").doesNotExist());
        come(borea).get(MARZO)
                .andExpect(jsonPath("$[*].ruolo", contains("RICHIEDENTE", "RICHIEDENTE")));
    }

    @Test
    @DisplayName("I giorni sono quelli di Roma: conta la mezzanotte italiana, non quella UTC")
    void giorniInOraDiRoma() throws Exception {
        UUID primoMarzo = dati.appuntamento(aurora, accoglienza, operatore,
                Instant.parse("2030-02-28T23:30:00Z"), "CONFERMATA");
        dati.appuntamento(aurora, accoglienza, operatore, Instant.parse("2030-02-28T22:30:00Z"), "CONFERMATA");
        UUID ultimoMarzo = dati.appuntamento(aurora, accoglienza, operatore,
                Instant.parse("2030-03-31T21:30:00Z"), "CONFERMATA");
        dati.appuntamento(aurora, accoglienza, operatore, Instant.parse("2030-03-31T22:30:00Z"), "CONFERMATA");

        come(operatore).get(MARZO)
                .andExpect(jsonPath("$[*].richiestaId", contains(primoMarzo.toString(), ultimoMarzo.toString())));
    }

    // ------------------------------------------------------------------ proposte

    @Test
    @DisplayName("L'erogatore vede la proposta corrente finché il Banco non conferma; la richiedente no")
    void proposteFinoAllaConferma() throws Exception {
        UUID richiesta = richiestaInProgrammazione();
        come(erogatrice).get(MARZO).andExpect(jsonPath("$", hasSize(0)));

        proponi(banco, richiesta, 0, "2030-03-14T10:30");
        come(erogatrice).get(MARZO)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].richiestaId").value(richiesta.toString()))
                .andExpect(jsonPath("$[0].stato").value("PROPOSTA_DEL_BANCO"))
                .andExpect(jsonPath("$[0].dataOra").value("2030-03-14T09:30:00Z"))
                .andExpect(jsonPath("$[0].luogo").value("Sede proposta"));
        come(aurora).get(MARZO).andExpect(jsonPath("$", hasSize(0)));

        proponi(erogatrice, richiesta, 1, "2030-03-15T16:00");
        come(erogatrice).get(MARZO)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].stato").value("IN_ATTESA_DEL_BANCO"))
                .andExpect(jsonPath("$[0].dataOra").value("2030-03-15T15:00:00Z"));

        come(banco).post("/api/richieste/{id}/proposte/{numero}/assenso", null, richiesta, 2)
                .andExpect(status().isOk());
        come(erogatrice).get(MARZO).andExpect(jsonPath("$[0].stato").value("IN_ATTESA_DEL_BANCO"));

        come(banco).post("/api/richieste/{id}/conferma", json(Map.of("modalita", "IN_PRESENZA",
                        "dataOra", "2030-03-15T16:00", "luogo", "Sede confermata", "nomeReferente", "Anna",
                        "cognomeReferente", "Rossi", "telefonoReferente", "081 000 0000")), richiesta)
                .andExpect(status().isOk());
        come(erogatrice).get(MARZO)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].stato").value("CONFERMATO"))
                .andExpect(jsonPath("$[0].luogo").value("Sede confermata"));
        come(aurora).get(MARZO)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].ruolo").value("RICHIEDENTE"))
                .andExpect(jsonPath("$[0].erogatore.nome").value("OPT erogatrice"))
                .andExpect(jsonPath("$[0].erogatore.ruolo").value("OPT"))
                .andExpect(jsonPath("$[0].referente.nome").value("Anna"));
    }

    @Test
    @DisplayName("Dopo l'assenso dell'erogatore alla proposta del Banco l'appuntamento aspetta il Banco")
    void assensoDellErogatore() throws Exception {
        UUID richiesta = richiestaInProgrammazione();
        proponi(banco, richiesta, 0, "2030-03-14T10:30");
        come(erogatrice).post("/api/richieste/{id}/proposte/{numero}/assenso", null, richiesta, 1)
                .andExpect(status().isOk());

        come(erogatrice).get(MARZO)
                .andExpect(jsonPath("$[0].stato").value("IN_ATTESA_DEL_BANCO"))
                .andExpect(jsonPath("$[0].dataOra").value("2030-03-14T09:30:00Z"));
    }

    // ------------------------------------------------------------------ conservazione dei dati

    @Test
    @DisplayName("Come nell'archivio, restano fuori le richieste con i dati scaduti, non quelle dopo la riattivazione")
    void conservazioneDeiDati() throws Exception {
        UUID propostaScaduta = richiestaInProgrammazione();
        UUID propostaNuova = richiestaInProgrammazione();
        proponi(banco, propostaScaduta, 0, "2030-03-14T10:30");
        proponi(banco, propostaNuova, 0, "2030-03-15T10:30");
        // Aurora revocata da sei anni e riattivata: i dati fino alla riattivazione restano scaduti per sempre.
        come(banco).post("/api/opt/{id}/revoca", null, aurora).andExpect(status().isOk());
        jdbc.update("update utenze_account set revocato_il = revocato_il - interval '6 years' where id = ?", aurora);
        come(banco).post("/api/opt/{id}/riattiva", null, aurora).andExpect(status().isOk());
        sessioni.remove(aurora);
        Instant riattivazione = jdbc.queryForObject("select dati_scaduti_fino_a from utenze_account where id = ?",
                Timestamp.class, aurora).toInstant();
        UUID scaduta = dati.appuntamento(aurora, accoglienza, operatore, Instant.parse("2030-03-05T09:00:00Z"),
                "CONFERMATA");
        UUID nuova = dati.appuntamento(aurora, orientamento, operatore, Instant.parse("2030-03-06T09:00:00Z"),
                "CONFERMATA");
        inviataIl(scaduta, riattivazione);
        inviataIl(nuova, riattivazione.plusSeconds(1));
        inviataIl(propostaNuova, riattivazione.plusSeconds(1));

        come(aurora).get(MARZO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].richiestaId", contains(nuova.toString())));
        come(operatore).get(MARZO)
                .andExpect(jsonPath("$[*].richiestaId", contains(nuova.toString())));
        come(erogatrice).get(MARZO)
                .andExpect(jsonPath("$[*].richiestaId", contains(propostaNuova.toString())));
    }

    // ------------------------------------------------------------------ periodo e accesso

    @ParameterizedTest(name = "{0} → errore su {1}")
    @CsvSource({
            "'', dal",
            "?dal=2030-03-01, al",
            "?al=2030-03-31, dal",
            "?dal=2030-03-31&al=2030-03-01, al",
            "?dal=2030-01-01&al=2030-04-03, al",
            "?dal=2030-02-30&al=2030-03-31, dal"
    })
    @DisplayName("Un periodo mancante, rovesciato, troppo lungo o con una data inesistente riceve 400 sul campo")
    void periodoNonValido(String parametri, String campo) throws Exception {
        come(operatore).get(CALENDARIO + parametri)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi." + campo).isString());
    }

    @Test
    @DisplayName("Novantadue giorni si possono leggere insieme")
    void periodoMassimo() throws Exception {
        come(operatore).get(CALENDARIO + "?dal=2030-01-01&al=2030-04-02").andExpect(status().isOk());
    }

    @Test
    @DisplayName("Il Banco non ha un calendario degli appuntamenti")
    void bancoEscluso() throws Exception {
        come(banco).get(MARZO).andExpect(status().isForbidden());
    }

    /** Lo user agent dell'app per iPhone, con il segno che aggiunge Capacitor (app/mobile/capacitor.config.js). */
    private static final String APP_IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) "
            + "AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148 PICUS-App/1.0.3 (iOS)";
    private static final String SAFARI_IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) "
            + "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.1 Mobile/15E148 Safari/604.1";

    private static HttpHeaders agente(String userAgent) {
        HttpHeaders intestazioni = new HttpHeaders();
        intestazioni.set(HttpHeaders.USER_AGENT, userAgent);
        return intestazioni;
    }

    @Test
    @DisplayName("Nell'app per telefono ogni area ha la barra in basso: Conteggi per le OPT, Schede per gli operatori")
    void barraDelTelefonoPerArea() throws Exception {
        UUID richiesta = dati.appuntamento(aurora, accoglienza, operatore, Instant.parse("2030-03-12T09:00:00Z"),
                "CONFERMATA");
        HttpHeaders app = agente(APP_IPHONE);

        come(aurora).get("/richieste/{id}?da=calendario", app, richiesta)
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"barra-schede\"")))
                .andExpect(content().string(containsString("<span class=\"etichetta\">Conteggi</span>")))
                .andExpect(content().string(containsString("<span>Conteggi</span>")))
                .andExpect(content().string(not(containsString("Monitoraggio</span>"))));
        come(operatore).get("/richieste/{id}?da=calendario", app, richiesta)
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<span class=\"etichetta\">Schede</span>")))
                .andExpect(content().string(containsString("<span>Schede</span>")))
                .andExpect(content().string(not(containsString("Scheda trimestrale</span>"))))
                .andExpect(content().string(not(containsString("Monitoraggio</span>"))));
        come(banco).get("/richieste/{id}?da=calendario", app, richiesta)
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "href=\"/banco/dashboard#utenze\" data-sezioni=\"utenze catalogo\"")))
                .andExpect(content().string(containsString("<span class=\"etichetta\">Gestione</span>")))
                .andExpect(content().string(containsString("<span class=\"etichetta\">Monitoraggio</span>")));
    }

    @Test
    @DisplayName("Nel browser del telefono non c'è la barra in basso: resta il menu laterale, come sul computer")
    void nelBrowserDelTelefonoIlMenuLaterale() throws Exception {
        UUID richiesta = dati.appuntamento(aurora, accoglienza, operatore, Instant.parse("2030-03-12T09:00:00Z"),
                "CONFERMATA");

        for (HttpHeaders browser : new HttpHeaders[] {agente(SAFARI_IPHONE), new HttpHeaders()}) {
            come(aurora).get("/richieste/{id}?da=calendario", browser, richiesta)
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("class=\"barra-schede\""))))
                    .andExpect(content().string(not(containsString("margine-app.js"))))
                    .andExpect(content().string(containsString("<span>Conteggi</span>")));
            come(banco).get("/banco/dashboard", browser)
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("class=\"gestione-scelta\""))))
                    .andExpect(content().string(not(containsString("class=\"barra-schede\""))));
        }
        come(banco).get("/banco/dashboard", agente(APP_IPHONE))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"gestione-scelta\"")))
                .andExpect(content().string(containsString("class=\"barra-schede\"")));
    }

    /** Etichetta del collegamento di ritorno nella testata, con la freccia indietro. */
    private static final String RITORNO_AL_CALENDARIO = "icons.svg#back\"></use></svg> <span>Calendario</span>";

    @Test
    @DisplayName("Dalla pagina della richiesta si torna al calendario della propria area")
    void ritornoAlCalendario() throws Exception {
        UUID richiesta = dati.appuntamento(aurora, accoglienza, operatore, Instant.parse("2030-03-12T09:00:00Z"),
                "CONFERMATA");

        come(aurora).get("/richieste/{id}?da=calendario", richiesta)
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/opt/dashboard#calendario\"")))
                .andExpect(content().string(containsString(RITORNO_AL_CALENDARIO)));
        come(operatore).get("/richieste/{id}?da=calendario", richiesta)
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/operatore/dashboard#calendario\"")))
                .andExpect(content().string(containsString(RITORNO_AL_CALENDARIO)));
        come(banco).get("/richieste/{id}?da=calendario", richiesta)
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("#calendario"))));
    }

    // ------------------------------------------------------------------ passi

    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }

    private void proponi(UUID autore, UUID richiesta, int revisione, String dataOra) throws Exception {
        come(autore).post("/api/richieste/{id}/proposte", json(Map.of("revisione", revisione,
                        "modalita", "IN_PRESENZA", "dataOra", dataOra, "luogo", "Sede proposta")), richiesta)
                .andExpect(status().isOk());
    }

    private UUID richiestaInProgrammazione() throws Exception {
        String invio = json(Map.of("misuraId", accoglienza, "tipoDestinatario", "PERSONA", "comuneCodice", "napoli",
                "description", "Descrizione sintetica riservata"));
        UUID id = UUID.fromString(JsonPath.read(come(aurora).post("/api/richieste", invio)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id"));
        come(banco).post("/api/richieste/{id}/presa-in-carico", null, id).andExpect(status().isOk());
        UUID contatto = UUID.fromString(JsonPath.read(come(banco).post("/api/richieste/{id}/contatti",
                        json(Map.of("erogatoreId", erogatrice.toString(), "ambito", "STESSO_COMUNE")), id)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id"));
        come(erogatrice).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": true}", contatto)
                .andExpect(status().isOk());
        come(banco).post("/api/contatti-disponibilita/{id}/assegnazione", null, contatto)
                .andExpect(status().isOk());
        return id;
    }

    private void inviataIl(UUID richiesta, Instant istante) {
        jdbc.update("update richieste set inviata_il = ? where id = ?", Timestamp.from(istante), richiesta);
    }

    private static String json(Map<String, ?> campi) {
        return JSON.writeValueAsString(campi);
    }
}
