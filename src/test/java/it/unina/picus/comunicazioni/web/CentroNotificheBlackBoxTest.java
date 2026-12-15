package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.hasKey;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi.PassaggioTrimestre;
import it.unina.picus.monitoraggio.CalendarioMonitoraggioDiProva;
import it.unina.picus.monitoraggio.interno.dominio.FigureDiProva;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventiRendicontazione;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.CambioTrimestre;
import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import tools.jackson.databind.json.JsonMapper;

/**
 * Test black box della #385 sui criteri di accettazione della User Story #382 "Consultare e filtrare le notifiche dal
 * centro notifiche".
 *
 * Fonti. Gli esiti attesi vengono dai 9 criteri, dalle regole e dal catalogo della #382 e dai criteri di
 * completamento della #385. Nei nomi dei test CA-nn indica l'n-esimo criterio della #382: CA-01 notifica nel centro
 * notifiche dalla più recente, con tipo, data e ora e collegamento, e contatore che aumenta; CA-02 nessuna notifica
 * all'account che compie l'azione; CA-03 filtri Richieste, Disponibilità, Comunicazioni, Monitoraggio e «Solo non
 * lette»; CA-04 lettura valida su tutti i dispositivi, anche con «Segna tutte come lette»; CA-05 una sola notifica
 * «Schede del trimestre complete» per passaggio; CA-06 «Nuove schede operatore da ricevere» alla riapertura di un
 * trimestre completo nel servizio di rendicontazione; CA-07 nuove richieste in coda solo come contatore della voce
 * «Richieste», che si azzera all'apertura della coda; CA-08 nessun accesso alle notifiche di un altro account
 * dall'API; CA-09 nessun dato degli assistiti né testo delle comunicazioni. CAT indica una riga del catalogo, ESC un
 * caso escluso.
 *
 * Approccio. Le azioni e le letture passano solo dalle rotte HTTP reali, con login reale e token CSRF
 * (SessioneDiProva). Il database si usa soltanto per preparare gli account (DatiSintetici), per il codice fiscale
 * degli operatori e per svuotare i dati prima e dopo ogni test. Per CA-06 il passaggio del trimestre arriva dal
 * servizio della rendicontazione, un sistema esterno: il test lo consegna al punto d'ingresso dei suoi eventi
 * (EventiRendicontazione), lo stesso che usa l'ascolto della coda dei messaggi. Dopo ogni azione si confrontano le notifiche nuove di
 * tutti gli account della prova, compresi l'autore dell'azione e gli account estranei, così un sistema che notifica
 * troppo o troppo poco non supera la suite.
 *
 * Tecniche. Classi di equivalenza su autore dell'azione (Banco, OPT richiedente, erogatore), destinatario (Banco con
 * due account, OPT richiedente, OPT erogatrice, Operatore, account estranei), filtro e stato di lettura; valori limite
 * su pagina e dimensione e sul limite «fino»; test negativi accanto ai positivi.
 *
 * Esecuzione: tag blackbox, US-382 e task-385; richiede Docker attivo per PostgreSQL 17.
 */
@IntegrazionePostgresql
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@Tag("blackbox")
@Tag("US-382")
@Tag("task-385")
@DisplayName("#385 Black box: centro notifiche (US #382)")
class CentroNotificheBlackBoxTest {

    private static final String NOTIFICHE = "/api/notifiche";
    private static final String NON_LETTE = NOTIFICHE + "/non-lette";
    private static final String SCHEDE = "/api/monitoraggio/schede";
    private static final String DESCRIZIONE_RISERVATA = "Descrizione riservata dell'assistito di prova";
    private static final String TITOLO_RISERVATO = "Oggetto riservato della comunicazione di prova";
    private static final String TESTO_RISERVATO = "Testo riservato della comunicazione di prova";
    private static final String MOTIVO = "Il supporto non è più necessario";
    private static final Set<String> CAMPI_NOTIFICA = Set.of("id", "tipo", "categoria", "registrataIl", "lettaIl",
        "richiestaId", "contattoId", "comunicazioneId", "anno", "trimestre", "nomeMisura", "comuneCodice", "azione");
    private static final String SCHEDA_OPERATORE = """
            {"inquadramento":{"luogoNascita":"Napoli","dataNascita":"1985-08-01",
            "contratto":"PART_TIME_INDETERMINATO","livello":"D1","costoOrario":18.4},
            "figure":[{"figura":"%s","ore":126.5}],
            "attivita":{"nuclei":{"incontrati":24,"serviziPubblici":9,"serviziPrivati":3},
            "destinatari":{"donne":31,"uomini":27},"eta":{"minori":12,"da18a29":9,"da30a64":29,"da65":8},
            "diCui":{"disabilita":4,"paesiTerzi":6,"stranieriMinoranze":9,"senzaDimora":2}}}""".formatted(FigureDiProva.ASSISTENTE_SOCIALE);
    private static final String SCHEDA_OPT = """
            {"attivita":{"nuclei":{"incontrati":10,"serviziPubblici":2,"serviziPrivati":1},
            "destinatari":{"donne":5,"uomini":4},"eta":{"minori":2,"da18a29":3,"da30a64":4,"da65":0},
            "diCui":{"disabilita":1,"paesiTerzi":1,"stranieriMinoranze":1,"senzaDimora":1}}}""";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Chi eroga nelle righe del catalogo «Erogatore, OPT o Operatore». */
    enum Erogatore { OPT, OPERATORE }

    /** Azione HTTP di un passo della prova. */
    @FunctionalInterface
    private interface Azione {
        void esegui() throws Exception;
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    /** Calendario del Monitoraggio: si compila solo il trimestre appena concluso, qui il 2° del 2026. */
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;
    /** Punto d'ingresso degli eventi del servizio della rendicontazione (sistema esterno, CA-06). */
    @Autowired
    private EventiRendicontazione eventiRendicontazione;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();
    /** Tutti gli account della prova con il loro nome, per i messaggi delle asserzioni. */
    private final Map<UUID, String> account = new LinkedHashMap<>();

    private long misura;
    private UUID banco;
    private UUID secondoBanco;
    private UUID titolare;
    private UUID erogatrice;
    private UUID optEstranea;
    private UUID operatore;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        calendario.dopo(2026, 2);
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();
        account.clear();
        misura = dati.misura("M01");
        banco = registra("Banco", dati.banco("Banco del centro notifiche"));
        secondoBanco = registra("secondo Banco", dati.banco("Secondo account del Banco"));
        titolare = registra("OPT titolare", dati.opt("OPT Aurora", "napoli"));
        erogatrice = registra("OPT erogatrice", dati.opt("OPT erogatrice", "napoli"));
        dati.offerta(erogatrice, misura);
        optEstranea = registra("OPT estranea", dati.opt("OPT Borea", "napoli"));
        operatore = registra("Operatore", dati.operatore("Marco Esposito", "INTERNO_BANCO", "napoli", false));
        codiceFiscale(operatore, "SPSMRC85M01F839V");
    }

    @AfterEach
    void ripristina() {
        calendario.ripristina();
        for (UUID id : account.keySet()) {
            jdbc.update("delete from registro_operazioni where account_id = ?", id);
        }
        dati.svuota();
    }

    // ------------------------------------------------------------------ CA-01, CA-02 e catalogo

    @Test
    @DisplayName("CAT · CA-02 La OPT annulla la propria richiesta: il Banco (ogni account) sì, lei no, l'erogatore "
        + "interpellato riceve il ritiro del contatto")
    void annullamentoDellaOpt() throws Exception {
        UUID richiesta = presaInCarico(titolare);
        interpella(richiesta, erogatrice);

        Map<UUID, List<String>> nuove = nuoveDopo(() -> annulla(titolare, richiesta));

        assertThat(nuove).isEqualTo(Map.of(
            banco, List.of("RICHIESTA_ANNULLATA"),
            secondoBanco, List.of("RICHIESTA_ANNULLATA"),
            erogatrice, List.of("CONTATTO_RITIRATO")));
    }

    @ParameterizedTest(name = "erogatore {0}")
    @EnumSource(Erogatore.class)
    @DisplayName("CAT · CA-02 La OPT annulla la propria richiesta confermata: il Banco (ogni account) e l'erogatore "
        + "assegnato ricevono «Richiesta assegnata annullata», lei no")
    void annullamentoDellaOptSuRichiestaConfermata(Erogatore tipoErogatore) throws Exception {
        UUID erogatore = erogatore(tipoErogatore);
        UUID richiesta = confermata(titolare, erogatore);

        Map<UUID, List<String>> nuove = nuoveDopo(() -> annulla(titolare, richiesta));

        assertThat(nuove).isEqualTo(Map.of(
            banco, List.of("RICHIESTA_ANNULLATA"),
            secondoBanco, List.of("RICHIESTA_ANNULLATA"),
            erogatore, List.of("RICHIESTA_ANNULLATA")));
    }

    @ParameterizedTest(name = "erogatore {0}")
    @EnumSource(Erogatore.class)
    @DisplayName("CAT · CA-02 Il Banco annulla una richiesta confermata: OPT richiedente ed erogatore sì, nessun "
        + "account del Banco")
    void annullamentoDelBanco(Erogatore tipoErogatore) throws Exception {
        UUID erogatore = erogatore(tipoErogatore);
        UUID richiesta = confermata(titolare, erogatore);

        Map<UUID, List<String>> nuove = nuoveDopo(() -> annulla(banco, richiesta));

        assertThat(nuove).isEqualTo(Map.of(
            titolare, List.of("RICHIESTA_ANNULLATA"),
            erogatore, List.of("RICHIESTA_ANNULLATA")));
    }

    @ParameterizedTest(name = "erogatore {0}")
    @EnumSource(Erogatore.class)
    @DisplayName("CAT · CA-02 L'erogatore annulla la richiesta assegnata: Banco e OPT richiedente sì, l'erogatore no")
    void annullamentoDellErogatore(Erogatore tipoErogatore) throws Exception {
        UUID erogatore = erogatore(tipoErogatore);
        UUID richiesta = confermata(titolare, erogatore);

        Map<UUID, List<String>> nuove = nuoveDopo(() -> annulla(erogatore, richiesta));

        assertThat(nuove).isEqualTo(Map.of(
            banco, List.of("RICHIESTA_ANNULLATA"),
            secondoBanco, List.of("RICHIESTA_ANNULLATA"),
            titolare, List.of("RICHIESTA_ANNULLATA")));
    }

    @Test
    @DisplayName("CAT Nuova richiesta di disponibilità a una OPT: solo l'erogatrice interpellata")
    void richiestaDiDisponibilitaAllaOpt() throws Exception {
        UUID richiesta = presaInCarico(titolare);

        Map<UUID, List<String>> nuove = nuoveDopo(() -> interpella(richiesta, erogatrice));

        assertThat(nuove).isEqualTo(Map.of(erogatrice, List.of("RICHIESTA_DISPONIBILITA")));
    }

    @Test
    @DisplayName("CAT Nuova richiesta di disponibilità a un Operatore: solo l'operatore interpellato")
    void richiestaDiDisponibilitaAllOperatore() throws Exception {
        UUID erogatore = registra("Operatore erogatore",
            dati.operatore("Anna Russo", "INTERNO_BANCO", "napoli", false, misura));
        dati.ritiraOfferta(erogatrice, misura);
        UUID richiesta = presaInCarico(titolare);

        Map<UUID, List<String>> nuove = nuoveDopo(() -> interpella(richiesta, erogatore));

        assertThat(nuove).isEqualTo(Map.of(erogatore, List.of("RICHIESTA_DISPONIBILITA")));
    }

    @Test
    @DisplayName("CAT Risposta dell'erogatore, disponibile o non disponibile: ogni account del Banco, non chi risponde")
    void rispostaDellErogatore() throws Exception {
        UUID prima = presaInCarico(titolare);
        UUID contattoSi = interpella(prima, erogatrice);
        UUID seconda = presaInCarico(titolare);
        UUID contattoNo = interpella(seconda, erogatrice);

        Map<UUID, List<String>> disponibile = nuoveDopo(() -> risponde(erogatrice, contattoSi, true));
        Map<UUID, List<String>> nonDisponibile = nuoveDopo(() -> risponde(erogatrice, contattoNo, false));

        assertThat(disponibile).isEqualTo(Map.of(
            banco, List.of("RISPOSTA_DISPONIBILE"),
            secondoBanco, List.of("RISPOSTA_DISPONIBILE")));
        assertThat(nonDisponibile).isEqualTo(Map.of(
            banco, List.of("RISPOSTA_NON_DISPONIBILE"),
            secondoBanco, List.of("RISPOSTA_NON_DISPONIBILE")));
    }

    @ParameterizedTest(name = "erogatore {0}")
    @EnumSource(Erogatore.class)
    @DisplayName("CAT Contatto ritirato dal Banco: solo l'erogatore interpellato, OPT o Operatore")
    void contattoRitirato(Erogatore tipoErogatore) throws Exception {
        UUID erogatore = erogatore(tipoErogatore);
        UUID richiesta = presaInCarico(titolare);
        UUID contatto = interpella(richiesta, erogatore);

        Map<UUID, List<String>> nuove = nuoveDopo(() -> ritira(richiesta, contatto));

        assertThat(nuove).isEqualTo(Map.of(erogatore, List.of("CONTATTO_RITIRATO")));
    }

    @Test
    @DisplayName("CAT · CA-02 Richiesta rifiutata: solo la OPT richiedente, nessun account del Banco")
    void rifiuto() throws Exception {
        UUID richiesta = presaInCarico(titolare);
        UUID contatto = interpella(richiesta, erogatrice);
        risponde(erogatrice, contatto, false);

        Map<UUID, List<String>> nuove = nuoveDopo(() -> rifiuta(richiesta));

        assertThat(nuove).isEqualTo(Map.of(titolare, List.of("RICHIESTA_RIFIUTATA")));
    }

    @ParameterizedTest(name = "erogatore {0}")
    @EnumSource(Erogatore.class)
    @DisplayName("CAT · CA-02 Accordo confermato: OPT richiedente ed erogatore assegnato (OPT o Operatore), nessun "
        + "account del Banco")
    void accordoConfermato(Erogatore tipoErogatore) throws Exception {
        UUID erogatore = erogatore(tipoErogatore);
        UUID richiesta = assegnata(titolare, erogatore);

        Map<UUID, List<String>> nuove = nuoveDopo(() -> conferma(richiesta));

        assertThat(nuove).isEqualTo(Map.of(
            titolare, List.of("ACCORDO_CONFERMATO"),
            erogatore, List.of("ACCORDO_CONFERMATO")));
    }

    @Test
    @DisplayName("CAT (#398) Proposta di appuntamento del Banco: solo l'erogatore assegnato")
    void propostaDelBanco() throws Exception {
        UUID richiesta = assegnata(titolare);

        Map<UUID, List<String>> nuove = nuoveDopo(() -> come(banco).post("/api/richieste/{id}/proposte",
            json(Map.of("modalita", "IN_PRESENZA", "dataOra", "2030-03-14T10:30", "luogo", "Sede di prova")),
            richiesta).andExpect(status().isOk()));

        assertThat(nuove).isEqualTo(Map.of(erogatrice, List.of("PROPOSTA_APPUNTAMENTO")));
    }

    @Test
    @DisplayName("CAT Comunicazione a tutte le OPT: una notifica a ogni OPT, nessuna al Banco né agli operatori")
    void comunicazioneAlleOpt() throws Exception {
        Map<UUID, List<String>> nuove = nuoveDopo(() -> comunicazione("TUTTE_LE_OPT", null));

        assertThat(nuove).isEqualTo(Map.of(
            titolare, List.of("COMUNICAZIONE_RICEVUTA"),
            erogatrice, List.of("COMUNICAZIONE_RICEVUTA"),
            optEstranea, List.of("COMUNICAZIONE_RICEVUTA")));
    }

    @Test
    @DisplayName("CAT Promemoria a tutti gli operatori: una notifica a ogni operatore, nessuna alle OPT né al Banco")
    void promemoriaAgliOperatori() throws Exception {
        Map<UUID, List<String>> nuove = nuoveDopo(() -> comunicazione("TUTTI_GLI_OPERATORI", "PROMEMORIA"));

        assertThat(nuove).isEqualTo(Map.of(operatore, List.of("PROMEMORIA_RICEVUTO")));
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource(delimiter = '|', value = {
        "GRUPPO_OPT             | OPT titolare",
        "GRUPPO_OPERATORI       | Operatore",
        "GRUPPO_OPT_E_OPERATORI | OPT titolare, Operatore"})
    @DisplayName("CAT Comunicazione a destinatari scelti: notifica ai soli scelti, nessuna a OPT e operatori non scelti "
        + "né al Banco")
    void comunicazioneAiDestinatariScelti(String tipo, String nomiScelti) throws Exception {
        registra("Operatore non scelto", dati.operatore("Luca Bianco", "ESTERNO_PAGATO_BANCO", "napoli", false));
        List<UUID> scelti = Stream.of(nomiScelti.split(",\\s*")).map(this::perNome).toList();

        Map<UUID, List<String>> nuove = nuoveDopo(() -> comunicazione(tipo, null, scelti));

        assertThat(nuove).containsOnlyKeys(scelti)
            .allSatisfy((id, tipi) -> assertThat(tipi).containsExactly("COMUNICAZIONE_RICEVUTA"));
    }

    @Test
    @DisplayName("CAT Il sollecito di lettura non duplica la notifica: resta una sola, di nuovo da leggere")
    void sollecitoSenzaDuplicati() throws Exception {
        UUID comunicazione = comunicazione("TUTTE_LE_OPT", null);
        come(titolare).post(NOTIFICHE + "/lettura", null).andExpect(status().isOk());
        assertThat(nonLette(titolare)).isZero();

        come(banco).post("/api/comunicazioni/{id}/sollecito", json(Map.of("destinatari", List.of(titolare.toString()))),
            comunicazione).andExpect(status().isOk());

        assertThat(notifiche(titolare, "")).singleElement()
            .satisfies(n -> assertThat(n.get("lettaIl")).isNull());
        assertThat(nonLette(titolare)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ CA-05, CA-06, CA-07 e casi esclusi

    @Test
    @DisplayName("CA-05 · ESC Le singole schede non notificano; l'ultima scheda attesa secondo il riepilogo del "
        + "Monitoraggio: una sola notifica per account del Banco")
    void schedeDelTrimestre() throws Exception {
        UUID anna = operatoreConScheda("seconda operatrice", "Anna Russo", "RSSNNA90A41F839P");

        Map<UUID, List<String>> primaScheda = nuoveDopo(() -> scheda(operatore, SCHEDA_OPERATORE));
        Map<UUID, List<String>> schedaOpt = nuoveDopo(() -> scheda(erogatrice, SCHEDA_OPT));
        riepilogoOperatori(1, 2);
        Map<UUID, List<String>> ultimaScheda = nuoveDopo(() -> scheda(anna, SCHEDA_OPERATORE));
        riepilogoOperatori(2, 2);

        assertThat(primaScheda).as("singola scheda").isEmpty();
        assertThat(schedaOpt).as("scheda di una OPT").isEmpty();
        assertThat(ultimaScheda).isEqualTo(Map.of(
            banco, List.of("SCHEDE_TRIMESTRE_COMPLETE"),
            secondoBanco, List.of("SCHEDE_TRIMESTRE_COMPLETE")));
        assertThat(notifiche(banco, "")).singleElement().satisfies(n -> {
            assertThat(n.get("categoria")).isEqualTo("MONITORAGGIO");
            assertThat(n.get("anno")).isEqualTo(2026);
            assertThat(n.get("trimestre")).isEqualTo(2);
        });
    }

    @Test
    @DisplayName("CA-05 Una scheda che arriva a trimestre già completo, da un operatore attivato dopo, non produce una "
        + "seconda notifica")
    void schedaDopoIlCompletamento() throws Exception {
        UUID anna = operatoreConScheda("seconda operatrice", "Anna Russo", "RSSNNA90A41F839P");
        scheda(operatore, SCHEDA_OPERATORE);
        scheda(anna, SCHEDA_OPERATORE);
        riepilogoOperatori(2, 2);
        assertThat(tipi(banco, "")).containsExactly("SCHEDE_TRIMESTRE_COMPLETE");

        UUID luca = operatoreConScheda("operatore attivato dopo", "Luca Bianco", "BNCLCU88C12F839K");
        riepilogoOperatori(2, 3);
        Map<UUID, List<String>> nuove = nuoveDopo(() -> scheda(luca, SCHEDA_OPERATORE));
        riepilogoOperatori(3, 3);

        assertThat(nuove).isEmpty();
        assertThat(tipi(banco, "")).containsExactly("SCHEDE_TRIMESTRE_COMPLETE");
        assertThat(tipi(secondoBanco, "")).containsExactly("SCHEDE_TRIMESTRE_COMPLETE");
    }

    @Test
    @DisplayName("CA-06 Riapertura di un trimestre completo nel servizio di rendicontazione: ogni account del Banco legge "
        + "«Nuove schede operatore da ricevere» con il trimestre riaperto, non quello di un altro periodo")
    void riaperturaDelTrimestre() throws Exception {
        passaggio(PassaggioTrimestre.COMPLETATO, 3, 1);
        passaggio(PassaggioTrimestre.COMPLETATO, 2, 1);

        Map<UUID, List<String>> nuove = nuoveDopo(() -> passaggio(PassaggioTrimestre.RIAPERTO, 3, 2));

        assertThat(nuove).isEqualTo(Map.of(
            banco, List.of("SCHEDE_TRIMESTRE_RIAPERTO"),
            secondoBanco, List.of("SCHEDE_TRIMESTRE_RIAPERTO")));
        for (UUID account : List.of(banco, secondoBanco)) {
            assertThat(notifiche(account, "categoria=monitoraggio"))
                .as("notifiche Monitoraggio di %s, dalla più recente", this.account.get(account))
                .extracting(n -> n.get("tipo"), n -> n.get("categoria"), n -> n.get("anno"), n -> n.get("trimestre"))
                .containsExactly(
                    tuple("SCHEDE_TRIMESTRE_RIAPERTO", "MONITORAGGIO", 2026, 3),
                    tuple("SCHEDE_TRIMESTRE_COMPLETE", "MONITORAGGIO", 2026, 2),
                    tuple("SCHEDE_TRIMESTRE_COMPLETE", "MONITORAGGIO", 2026, 3));
        }
        assertThat(nonLette(banco)).isEqualTo(3);
    }

    @Test
    @DisplayName("CA-07 · ESC Le nuove richieste in coda aumentano il contatore «Richieste» del Banco, senza notifiche; "
        + "aprire la coda lo azzera")
    void nuoveRichiesteInCoda() throws Exception {
        come(banco).post("/api/richieste/coda/apertura", null).andExpect(status().isOk())
            .andExpect(jsonPath("$.nuove").value(0));

        Map<UUID, List<String>> nuove = nuoveDopo(() -> {
            inviata(titolare);
            inviata(optEstranea);
        });

        assertThat(nuove).isEmpty();
        come(banco).get("/api/richieste/coda/nuove").andExpect(status().isOk())
            .andExpect(jsonPath("$.nuove").value(2));
        assertThat(nonLette(banco)).isZero();

        come(banco).post("/api/richieste/coda/apertura", null).andExpect(status().isOk())
            .andExpect(jsonPath("$.nuove").value(0));
        come(banco).get("/api/richieste/coda/nuove").andExpect(jsonPath("$.nuove").value(0));
    }

    @Test
    @DisplayName("ESC La risposta arrivata dopo il ritiro riceve 409 e resta una nota del contatto: nessuna notifica a "
        + "nessuno")
    void rispostaDopoIlRitiro() throws Exception {
        UUID richiesta = presaInCarico(titolare);
        UUID contatto = interpella(richiesta, erogatrice);
        ritira(richiesta, contatto);

        Map<UUID, List<String>> nuove = nuoveDopo(() ->
            come(erogatrice).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": true}", contatto)
                .andExpect(status().isConflict()));

        // la risposta è stata gestita come tardiva: la nota esiste sul contatto, per l'erogatore che ha risposto
        come(erogatrice).get("/api/avvisi").andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.tipo == 'RISPOSTA_TARDIVA')].contattoId").value(contatto.toString()));
        assertThat(nuove).isEmpty();
        assertThat(tipi(erogatrice, "")).containsExactly("CONTATTO_RITIRATO", "RICHIESTA_DISPONIBILITA");
    }

    // ------------------------------------------------------------------ CA-01, CA-03: elenco, contatore e filtri

    @Test
    @DisplayName("CA-01 Elenco dalla più recente con tipo, filtro, data e ora e collegamento; il contatore aumenta")
    void elencoEContatore() throws Exception {
        assertThat(nonLette(erogatrice)).isZero();
        Instant inizio = Instant.now();

        UUID richiesta = assegnata(titolare);
        assertThat(nonLette(erogatrice)).isEqualTo(1);
        conferma(richiesta);
        assertThat(nonLette(erogatrice)).isEqualTo(2);
        UUID comunicazione = comunicazione("TUTTE_LE_OPT", null);
        assertThat(nonLette(erogatrice)).isEqualTo(3);

        List<Map<String, Object>> elenco = notifiche(erogatrice, "");
        assertThat(elenco).extracting(n -> n.get("tipo"))
            .containsExactly("COMUNICAZIONE_RICEVUTA", "ACCORDO_CONFERMATO", "RICHIESTA_DISPONIBILITA");
        assertThat(elenco).extracting(n -> n.get("categoria"))
            .containsExactly("COMUNICAZIONI", "RICHIESTE", "DISPONIBILITA");
        List<Instant> istanti = elenco.stream().map(n -> Instant.parse((String) n.get("registrataIl"))).toList();
        assertThat(istanti).isSortedAccordingTo((a, b) -> b.compareTo(a));
        assertThat(istanti).allSatisfy(istante -> assertThat(istante).isBetween(inizio, Instant.now()));
        assertThat(elenco.get(0).get("comunicazioneId")).isEqualTo(comunicazione.toString());
        assertThat(elenco.get(1).get("richiestaId")).isEqualTo(richiesta.toString());
        assertThat(elenco.get(2).get("contattoId")).isNotNull();
        assertThat(elenco).allSatisfy(n -> assertThat(n.get("lettaIl")).isNull());
    }

    @Test
    @DisplayName("CA-03 Ogni filtro mostra solo le sue notifiche; «Solo non lette» toglie quelle lette, anche insieme")
    void filtri() throws Exception {
        UUID richiesta = assegnata(titolare);
        conferma(richiesta);
        comunicazione("TUTTE_LE_OPT", null);
        String accordo = idNotifica(erogatrice, "ACCORDO_CONFERMATO");
        come(erogatrice).post(NOTIFICHE + "/{id}/lettura", null, accordo).andExpect(status().isNoContent());

        assertThat(tipi(erogatrice, "categoria=richieste")).containsExactly("ACCORDO_CONFERMATO");
        assertThat(tipi(erogatrice, "categoria=disponibilita")).containsExactly("RICHIESTA_DISPONIBILITA");
        assertThat(tipi(erogatrice, "categoria=comunicazioni")).containsExactly("COMUNICAZIONE_RICEVUTA");
        assertThat(tipi(erogatrice, "categoria=monitoraggio")).isEmpty();
        assertThat(tipi(erogatrice, "nonLette=true"))
            .containsExactly("COMUNICAZIONE_RICEVUTA", "RICHIESTA_DISPONIBILITA");
        assertThat(tipi(erogatrice, "nonLette=false")).hasSize(3);
        assertThat(tipi(erogatrice, "categoria=richieste&nonLette=true")).isEmpty();
        assertThat(tipi(erogatrice, "categoria=disponibilita&nonLette=true")).containsExactly("RICHIESTA_DISPONIBILITA");
        come(erogatrice).get(NOTIFICHE + "?categoria=richieste").andExpect(jsonPath("$.totale").value(1));
    }

    @Test
    @DisplayName("CA-01 Valori limite delle pagine: dimensione 1 e 100 valide, la pagina oltre l'ultima è vuota")
    void pagine() throws Exception {
        comunicazione("TUTTE_LE_OPT", null);
        comunicazione("TUTTE_LE_OPT", null);
        comunicazione("TUTTE_LE_OPT", null);
        List<Map<String, Object>> tutte = notifiche(titolare, "");

        assertThat(tutte).hasSize(3);
        come(titolare).get(NOTIFICHE + "?dimensione=1&pagina=0").andExpect(status().isOk())
            .andExpect(jsonPath("$.totale").value(3))
            .andExpect(jsonPath("$.elementi.length()").value(1))
            .andExpect(jsonPath("$.elementi[0].id").value(tutte.get(0).get("id")));
        come(titolare).get(NOTIFICHE + "?dimensione=1&pagina=2")
            .andExpect(jsonPath("$.elementi[0].id").value(tutte.get(2).get("id")));
        come(titolare).get(NOTIFICHE + "?dimensione=1&pagina=3")
            .andExpect(jsonPath("$.totale").value(3))
            .andExpect(jsonPath("$.elementi.length()").value(0));
    }

    @ParameterizedTest(name = "GET {0}: 400 su {1}")
    @CsvSource({
        "?categoria=altro, categoria",
        "?nonLette=forse, nonLette",
        "?pagina=-1, pagina",
        "?dimensione=0, dimensione",
        "?dimensione=101, dimensione"})
    @DisplayName("CA-01 · CA-03 Parametri dell'elenco non validi: 400 con il campo da correggere")
    void parametriDellElencoNonValidi(String parametri, String campo) throws Exception {
        come(titolare).get(NOTIFICHE + parametri)
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi", hasKey(campo)));
    }

    @ParameterizedTest(name = "POST {0}: 400 su {1}")
    @CsvSource({
        "?categoria=altro, categoria",
        "?fino=ieri, fino"})
    @DisplayName("CA-04 Parametri di «Segna tutte come lette» non validi: 400 con il campo e nessuna notifica segnata")
    void parametriDellaLetturaNonValidi(String parametri, String campo) throws Exception {
        comunicazione("TUTTE_LE_OPT", null);

        come(titolare).post(NOTIFICHE + "/lettura" + parametri, null)
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi", hasKey(campo)));

        assertThat(nonLette(titolare)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ CA-04: lettura su più dispositivi

    @Test
    @DisplayName("CA-04 Aperta su un dispositivo, la notifica risulta letta anche sull'altro e il contatore scende")
    void letturaSuDueDispositivi() throws Exception {
        comunicazione("TUTTE_LE_OPT", null);
        comunicazione("TUTTE_LE_OPT", null);
        SessioneDiProva telefono = accesso.accedi(titolare);
        SessioneDiProva computer = accesso.accedi(titolare);
        String prima = (String) notifiche(telefono, "").get(1).get("id");

        telefono.post(NOTIFICHE + "/{id}/lettura", null, prima).andExpect(status().isNoContent());

        assertThat(nonLette(computer)).isEqualTo(1);
        Map<String, Object> vistaDalComputer = notifiche(computer, "").stream()
            .filter(n -> prima.equals(n.get("id"))).findFirst().orElseThrow();
        assertThat(vistaDalComputer.get("lettaIl")).isNotNull();
        assertThat(notifiche(computer, "nonLette=true")).extracting(n -> n.get("id")).doesNotContain(prima);
    }

    @Test
    @DisplayName("CA-04 Riaprire una notifica già letta non cambia l'istante della prima lettura")
    void riaperturaIdempotente() throws Exception {
        comunicazione("TUTTE_LE_OPT", null);
        String id = idNotifica(titolare, "COMUNICAZIONE_RICEVUTA");
        come(titolare).post(NOTIFICHE + "/{id}/lettura", null, id).andExpect(status().isNoContent());
        Object primaLettura = notifiche(titolare, "").get(0).get("lettaIl");

        accesso.accedi(titolare).post(NOTIFICHE + "/{id}/lettura", null, id).andExpect(status().isNoContent());

        assertThat(notifiche(titolare, "").get(0).get("lettaIl")).isEqualTo(primaLettura);
    }

    @Test
    @DisplayName("CA-04 «Segna tutte come lette» da un dispositivo azzera il contatore anche sull'altro")
    void segnaTutteSuDueDispositivi() throws Exception {
        UUID richiesta = assegnata(titolare);
        conferma(richiesta);
        comunicazione("TUTTE_LE_OPT", null);
        SessioneDiProva telefono = accesso.accedi(erogatrice);
        SessioneDiProva computer = accesso.accedi(erogatrice);

        computer.post(NOTIFICHE + "/lettura", null).andExpect(status().isOk()).andExpect(jsonPath("$.lette").value(3));

        assertThat(nonLette(telefono)).isZero();
        assertThat(notifiche(telefono, "")).allSatisfy(n -> assertThat(n.get("lettaIl")).isNotNull());
        computer.post(NOTIFICHE + "/lettura", null).andExpect(jsonPath("$.lette").value(0));
    }

    @Test
    @DisplayName("CA-04 «Segna tutte come lette» di un solo filtro lascia da leggere le altre categorie")
    void segnaTutteDiUnFiltro() throws Exception {
        UUID richiesta = assegnata(titolare);
        conferma(richiesta);
        comunicazione("TUTTE_LE_OPT", null);

        come(erogatrice).post(NOTIFICHE + "/lettura?categoria=richieste", null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.lette").value(1));

        assertThat(tipi(erogatrice, "nonLette=true"))
            .containsExactly("COMUNICAZIONE_RICEVUTA", "RICHIESTA_DISPONIBILITA");
        assertThat(nonLette(erogatrice)).isEqualTo(2);
    }

    @Test
    @DisplayName("CA-04 Con «fino» resta da leggere la notifica arrivata dopo l'ultima lettura dell'elenco")
    void segnaTutteFino() throws Exception {
        comunicazione("TUTTE_LE_OPT", null);
        comunicazione("TUTTE_LE_OPT", null);
        String fino = (String) notifiche(titolare, "").get(0).get("registrataIl");
        UUID arrivataDopo = comunicazione("TUTTE_LE_OPT", null);

        come(titolare).post(NOTIFICHE + "/lettura?fino=" + fino, null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.lette").value(2));

        assertThat(notifiche(titolare, "nonLette=true")).singleElement()
            .satisfies(n -> assertThat(n.get("comunicazioneId")).isEqualTo(arrivataDopo.toString()));
        assertThat(nonLette(titolare)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ CA-08: solo le proprie notifiche

    @Test
    @DisplayName("CA-08 Un altro account, OPT o Banco, non apre la notifica altrui: 404 e la notifica resta da leggere")
    void aperturaDiUnaNotificaAltrui() throws Exception {
        comunicazione("TUTTE_LE_OPT", null);
        String diTitolare = idNotifica(titolare, "COMUNICAZIONE_RICEVUTA");

        come(erogatrice).post(NOTIFICHE + "/{id}/lettura", null, diTitolare).andExpect(status().isNotFound());
        come(banco).post(NOTIFICHE + "/{id}/lettura", null, diTitolare).andExpect(status().isNotFound());

        assertThat(notifiche(titolare, "")).singleElement().satisfies(n -> {
            assertThat(n.get("id")).isEqualTo(diTitolare);
            assertThat(n.get("lettaIl")).isNull();
        });
        come(titolare).post(NOTIFICHE + "/{id}/lettura", null, diTitolare).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("CA-08 Una notifica inesistente non si apre: 404")
    void aperturaDiUnaNotificaInesistente() throws Exception {
        come(titolare).post(NOTIFICHE + "/{id}/lettura", null, UUID.randomUUID()).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("CA-08 Parametri inventati per scegliere un altro destinatario sono ignorati: si leggono le proprie")
    void elencoDiUnAltroDestinatario() throws Exception {
        comunicazione("TUTTE_LE_OPT", null);
        String diTitolare = idNotifica(titolare, "COMUNICAZIONE_RICEVUTA");
        String diErogatrice = idNotifica(erogatrice, "COMUNICAZIONE_RICEVUTA");

        assertThat(notifiche(erogatrice, "destinatarioId=" + titolare + "&accountId=" + titolare))
            .extracting(n -> n.get("id")).containsExactly(diErogatrice).doesNotContain(diTitolare);
    }

    @Test
    @DisplayName("CA-08 «Segna tutte come lette» di un account non tocca le notifiche degli altri")
    void segnaTutteSoloLeProprie() throws Exception {
        comunicazione("TUTTE_LE_OPT", null);

        come(optEstranea).post(NOTIFICHE + "/lettura", null).andExpect(jsonPath("$.lette").value(1));

        assertThat(nonLette(optEstranea)).isZero();
        assertThat(nonLette(titolare)).isEqualTo(1);
        assertThat(nonLette(erogatrice)).isEqualTo(1);
    }

    @Test
    @DisplayName("CA-08 Senza sessione nessuna rotta del centro notifiche risponde con dati: 401")
    void senzaSessione() throws Exception {
        comunicazione("TUTTE_LE_OPT", null);
        String id = idNotifica(titolare, "COMUNICAZIONE_RICEVUTA");
        SessioneDiProva anonima = SessioneDiProva.anonima(mvc);

        anonima.get(NOTIFICHE).andExpect(status().isUnauthorized());
        anonima.get(NON_LETTE).andExpect(status().isUnauthorized());
        anonima.post(NOTIFICHE + "/{id}/lettura", null, id).andExpect(status().isUnauthorized());
        anonima.post(NOTIFICHE + "/lettura", null).andExpect(status().isUnauthorized());

        assertThat(nonLette(titolare)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ CA-09: nessun dato degli assistiti

    @Test
    @DisplayName("CA-09 Le notifiche portano solo riferimenti: nessuna descrizione, oggetto o testo delle comunicazioni")
    void soloRiferimenti() throws Exception {
        UUID richiesta = presaInCarico(titolare);
        UUID contatto = interpella(richiesta, erogatrice);
        risponde(erogatrice, contatto, false);
        rifiuta(richiesta);
        comunicazione("TUTTE_LE_OPT", null);

        for (UUID destinatario : List.of(banco, titolare, erogatrice)) {
            String corpo = corpoNotifiche(come(destinatario), "");
            List<Map<String, Object>> elenco = JsonPath.read(corpo, "$.elementi");
            assertThat(elenco).as("notifiche di %s", account.get(destinatario)).isNotEmpty();
            assertThat(elenco).allSatisfy(n -> assertThat(CAMPI_NOTIFICA).containsAll(n.keySet()));
            assertThat(corpo).doesNotContain(DESCRIZIONE_RISERVATA, TITOLO_RISERVATO, TESTO_RISERVATO, "OPT Aurora",
                "@picus.test");
        }
    }

    // ------------------------------------------------------------------ passi della prova

    private UUID registra(String nome, UUID id) {
        account.put(id, nome);
        return id;
    }

    /** Account della prova registrato con il nome indicato. */
    private UUID perNome(String nome) {
        return account.entrySet().stream().filter(voce -> voce.getValue().equals(nome)).map(Map.Entry::getKey)
            .findFirst().orElseThrow(() -> new IllegalArgumentException("account della prova sconosciuto: " + nome));
    }

    /** Operatore attivo nel comune della prova, con il codice fiscale che serve per inviare la scheda trimestrale. */
    private UUID operatoreConScheda(String nome, String nominativo, String codiceFiscale) {
        UUID id = registra(nome, dati.operatore(nominativo, "ESTERNO_PAGATO_BANCO", "napoli", false));
        codiceFiscale(id, codiceFiscale);
        return id;
    }

    private void codiceFiscale(UUID operatoreId, String codice) {
        jdbc.update("update utenze_profili_operatore set codice_fiscale = ? where account_id = ?", codice, operatoreId);
    }

    private SessioneDiProva come(UUID id) throws Exception {
        SessioneDiProva sessione = sessioni.get(id);
        if (sessione == null) {
            sessione = accesso.accedi(id);
            sessioni.put(id, sessione);
        }
        return sessione;
    }

    private static String json(Map<String, ?> campi) {
        return JSON.writeValueAsString(campi);
    }

    private static UUID id(ResultActions risposta) throws Exception {
        return UUID.fromString(JsonPath.read(risposta.andReturn().getResponse()
            .getContentAsString(StandardCharsets.UTF_8), "$.id"));
    }

    private UUID inviata(UUID opt) throws Exception {
        return id(come(opt).post("/api/richieste", json(Map.of("misuraId", misura, "tipoDestinatario", "PERSONA",
            "comuneCodice", "napoli", "description", DESCRIZIONE_RISERVATA))).andExpect(status().isCreated()));
    }

    private UUID presaInCarico(UUID opt) throws Exception {
        UUID richiesta = inviata(opt);
        come(banco).post("/api/richieste/{id}/presa-in-carico", null, richiesta).andExpect(status().isOk());
        return richiesta;
    }

    private UUID interpella(UUID richiesta, UUID erogatore) throws Exception {
        return id(come(banco).post("/api/richieste/{id}/contatti",
                json(Map.of("erogatoreId", erogatore.toString(), "ambito", "STESSO_COMUNE")), richiesta)
            .andExpect(status().isCreated()));
    }

    private void risponde(UUID erogatore, UUID contatto, boolean disponibile) throws Exception {
        come(erogatore).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": " + disponibile + "}",
            contatto).andExpect(status().isOk());
    }

    private void ritira(UUID richiesta, UUID contatto) throws Exception {
        come(banco).post("/api/richieste/{id}/contatti/{contatto}/ritiro", null, richiesta, contatto)
            .andExpect(status().isOk());
    }

    /**
     * Erogatore della prova per le righe del catalogo «Erogatore, OPT o Operatore»: la OPT erogatrice, oppure un
     * Operatore nuovo che eroga la misura nello stesso comune (account con profilo personale, non organizzativo).
     */
    private UUID erogatore(Erogatore tipo) {
        return switch (tipo) {
            case OPT -> erogatrice;
            case OPERATORE -> registra("Operatore erogatore",
                dati.operatore("Paolo Ferri", "INTERNO_BANCO", "napoli", false, misura));
        };
    }

    /** Richiesta assegnata all'erogatrice, che ha risposto disponibile. */
    private UUID assegnata(UUID opt) throws Exception {
        return assegnata(opt, erogatrice);
    }

    /** Richiesta assegnata all'erogatore indicato, che ha risposto disponibile. */
    private UUID assegnata(UUID opt, UUID erogatore) throws Exception {
        UUID richiesta = presaInCarico(opt);
        UUID contatto = interpella(richiesta, erogatore);
        risponde(erogatore, contatto, true);
        come(banco).post("/api/contatti-disponibilita/{id}/assegnazione", null, contatto).andExpect(status().isOk());
        return richiesta;
    }

    private void conferma(UUID richiesta) throws Exception {
        come(banco).post("/api/richieste/{id}/conferma", json(Map.of("modalita", "IN_PRESENZA",
                "dataOra", "2030-03-14T10:30", "luogo", "Sede di prova", "nomeReferente", "Referente",
                "cognomeReferente", "Sintetico", "telefonoReferente", "+39 081 000 0000")), richiesta)
            .andExpect(status().isOk());
    }

    private UUID confermata(UUID opt, UUID erogatore) throws Exception {
        UUID richiesta = assegnata(opt, erogatore);
        conferma(richiesta);
        return richiesta;
    }

    private void annulla(UUID autore, UUID richiesta) throws Exception {
        come(autore).post("/api/richieste/{id}/annullamento", json(Map.of("motivo", MOTIVO)), richiesta)
            .andExpect(status().isOk());
    }

    private void rifiuta(UUID richiesta) throws Exception {
        come(banco).post("/api/richieste/{id}/rifiuta", null, richiesta).andExpect(status().isOk());
    }

    private UUID comunicazione(String destinatariTipo, String genere) throws Exception {
        return comunicazione(destinatariTipo, genere, List.of());
    }

    /** Comunicazione del Banco; per i tipi GRUPPO_* gli account scelti vanno in gruppo. */
    private UUID comunicazione(String destinatariTipo, String genere, List<UUID> gruppo) throws Exception {
        Map<String, Object> campi = new HashMap<>(Map.of("titolo", TITOLO_RISERVATO, "contenuto", TESTO_RISERVATO,
            "destinatariTipo", destinatariTipo));
        if (genere != null) {
            campi.put("genere", genere);
        }
        if (!gruppo.isEmpty()) {
            campi.put("gruppo", gruppo.stream().map(UUID::toString).toList());
        }
        return id(come(banco).post("/api/comunicazioni", json(campi)).andExpect(status().isCreated()));
    }

    /** Avanzamento delle schede degli operatori nel riepilogo del trimestre, come lo vede il Banco. */
    private void riepilogoOperatori(int ricevute, int attese) throws Exception {
        come(banco).get("/api/monitoraggio/trimestri/2026/2").andExpect(status().isOk())
            .andExpect(jsonPath("$.operatori.ricevute").value(ricevute))
            .andExpect(jsonPath("$.operatori.attese").value(attese));
    }

    /**
     * Passaggio del trimestre del 2026 come lo consegna il servizio della rendicontazione, con un identificativo di
     * messaggio nuovo: il servizio è un sistema esterno e questo è il suo punto d'ingresso in PICUS.
     */
    private void passaggio(PassaggioTrimestre passaggio, int trimestre, int progressivo) {
        assertThat(eventiRendicontazione.elabora(UUID.randomUUID(),
            new CambioTrimestre(passaggio, 2026, trimestre, progressivo))).as("messaggio elaborato").isTrue();
    }

    private void scheda(UUID autore, String corpo) throws Exception {
        come(autore).post(SCHEDE + "?anno=2026&trimestre=2", corpo).andExpect(status().isCreated());
    }

    /** Corpo JSON della prima pagina di notifiche (al più 100), con i parametri in più indicati. */
    private static String corpoNotifiche(SessioneDiProva sessione, String parametri) throws Exception {
        return sessione.get(NOTIFICHE + "?dimensione=100" + (parametri.isEmpty() ? "" : "&" + parametri))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private List<Map<String, Object>> notifiche(SessioneDiProva sessione, String parametri) throws Exception {
        return JsonPath.read(corpoNotifiche(sessione, parametri), "$.elementi");
    }

    private List<Map<String, Object>> notifiche(UUID id, String parametri) throws Exception {
        return notifiche(come(id), parametri);
    }

    private List<String> tipi(UUID id, String parametri) throws Exception {
        return notifiche(id, parametri).stream().map(n -> (String) n.get("tipo")).toList();
    }

    private long nonLette(SessioneDiProva sessione) throws Exception {
        Number numero = JsonPath.read(sessione.get(NON_LETTE).andExpect(status().isOk()).andReturn().getResponse()
            .getContentAsString(StandardCharsets.UTF_8), "$.nonLette");
        return numero.longValue();
    }

    private long nonLette(UUID id) throws Exception {
        return nonLette(come(id));
    }

    private String idNotifica(UUID id, String tipo) throws Exception {
        return notifiche(id, "").stream().filter(n -> tipo.equals(n.get("tipo"))).map(n -> (String) n.get("id"))
            .findFirst().orElseThrow();
    }

    /**
     * Esegue l'azione e restituisce, per ogni account della prova che ne ha ricevute, i tipi delle notifiche nuove
     * dalla più recente. Gli account senza notifiche nuove non compaiono.
     */
    private Map<UUID, List<String>> nuoveDopo(Azione azione) throws Exception {
        Map<UUID, Set<Object>> prima = new HashMap<>();
        for (UUID id : account.keySet()) {
            prima.put(id, Set.copyOf(notifiche(id, "").stream().map(n -> n.get("id")).toList()));
        }
        azione.esegui();
        Map<UUID, List<String>> nuove = new HashMap<>();
        for (UUID id : account.keySet()) {
            List<String> tipi = notifiche(id, "").stream().filter(n -> !prima.get(id).contains(n.get("id")))
                .map(n -> (String) n.get("tipo")).toList();
            if (!tipi.isEmpty()) {
                nuove.put(id, tipi);
            }
        }
        return nuove;
    }
}
