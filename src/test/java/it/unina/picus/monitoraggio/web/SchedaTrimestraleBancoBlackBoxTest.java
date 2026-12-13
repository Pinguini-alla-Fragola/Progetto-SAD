package it.unina.picus.monitoraggio.web;

import static it.unina.picus.shared.ClientHttp.assertDiniegoSenzaCorpo;
import static it.unina.picus.shared.ClientHttp.assertNonAutenticatoSenzaDati;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.monitoraggio.CalendarioMonitoraggioDiProva;
import it.unina.picus.monitoraggio.interno.dominio.FigureDiProva;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.ClientHttp.Csrf;
import it.unina.picus.shared.ScenarioAccessi;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * Suite black box del task
 * <a href="https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/368">#368 Collaudare la nuova scheda
 * trimestrale e il riepilogo Banco</a>, per le storie #58 (scheda trimestrale dell'operatore) e #57 (riepilogo del
 * Banco); collauda #363-#366.
 *
 * <h2>Fonti</h2>
 * <p>Gli esiti attesi vengono da {@code docs/requirements/regole-funzionali.md}, sezione «Comunicazioni e
 * monitoraggio», e dai criteri C1-C4 del task. Da {@code src/main} si leggono solo rotte, nomi dei campi e formati:
 * {@code /api/monitoraggio/schede} (modulo, invio, {@code mie}, dettaglio, rettifica, Excel),
 * {@code /api/monitoraggio/trimestri} (anni, quadro, invii, totali.xlsx, schede.zip),
 * {@code /api/monitoraggio/configurazione-schede} (finestra delle rettifiche degli operatori),
 * {@code /api/operatore/profilo} e le dashboard {@code /banco|/opt|/operatore/dashboard}.</p>
 *
 * <h2>Approccio</h2>
 * <ul>
 *   <li>Account nuovi per ogni test ({@link ScenarioAccessi}); nel database si scrivono solo dati preparatori:
 *       nome, cognome e codice fiscale sintetici del profilo. Invii, rettifiche, apertura della finestra e modifica
 *       del profilo passano dalle rotte HTTP reali, con login e token CSRF ({@link ClientHttp}).</li>
 *   <li>Ogni test che legge totali usa un trimestre riservato solo a lui, fra il 2001 e il 2019; gli elenchi si
 *       filtrano per identificativo e le «attese» non si confrontano mai in valore assoluto.</li>
 *   <li>Il primo invio vale solo per l'ultimo trimestre concluso: per inviare e aprire il modulo di un trimestre
 *       riservato, la suite porta per quella sola richiesta il calendario del monitoraggio
 *       ({@link CalendarioMonitoraggioDiProva}) al trimestre successivo, poi lo riporta all'orologio di sistema.</li>
 *   <li>La finestra delle rettifiche è uno stato condiviso: la classe gira su un solo thread e la ripristina dopo
 *       ogni test.</li>
 *   <li>«Senza registrazione» e «invariata» si verificano rileggendo dalle rotte prima e dopo il tentativo.</li>
 * </ul>
 *
 * <h2>Esecuzione</h2>
 * <p>{@code mvnw.cmd test -Dgroups=issue-368}, con Docker attivo per PostgreSQL 17.</p>
 */
@Tag("issue-368")
@DisplayName("#368 · Scheda trimestrale dell'operatore e riepilogo del Banco")
@Execution(ExecutionMode.SAME_THREAD)
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
class SchedaTrimestraleBancoBlackBoxTest extends BlackBoxPostgresTest {

    private static final String SCHEDE = "/api/monitoraggio/schede";
    private static final String TRIMESTRI = "/api/monitoraggio/trimestri";
    private static final String FINESTRA = "/api/monitoraggio/configurazione-schede";
    private static final String PROFILO = "/api/operatore/profilo";
    private static final ZoneId ROMA = ZoneId.of("Europe/Rome");
    /** Figura e ore dell'unica figura professionale del corpo dell'operatore. */
    private static final String FIGURA = "figure[0].figura";
    private static final String ORE = "figure[0].ore";
    /** Le tre figure che la migrazione mette nell'elenco del Banco, con i loro identificativi. */
    private static final String ASSISTENTE_SOCIALE = FigureDiProva.ASSISTENTE_SOCIALE.toString();
    private static final String PSICOLOGO = FigureDiProva.PSICOLOGO.toString();
    private static final String MEDIATORE = FigureDiProva.MEDIATORE.toString();
    private static final Pattern ELEMENTO = Pattern.compile("(\\w+)\\[(\\d+)]");

    /** Trimestre già concluso dei test che non leggono totali: fuori dall'intervallo riservato 2001-2019. */
    private static final int[] SENZA_TOTALI = {2020, 1};

    /** Campi dell'attività nell'ordine delle voci dei totali ({@link #VOCI}). */
    private static final List<String> CAMPI = List.of(
            "attivita.nuclei.incontrati", "attivita.nuclei.serviziPubblici", "attivita.nuclei.serviziPrivati",
            "attivita.destinatari.donne", "attivita.destinatari.uomini",
            "attivita.eta.minori", "attivita.eta.da18a29", "attivita.eta.da30a64", "attivita.eta.da65",
            "attivita.diCui.disabilita", "attivita.diCui.paesiTerzi", "attivita.diCui.stranieriMinoranze",
            "attivita.diCui.senzaDimora");
    /** Voci dei totali del Banco, nello stesso ordine di {@link #CAMPI}. */
    private static final List<String> VOCI = List.of(
            "NUCLEI_INCONTRATI", "NUCLEI_SERVIZI_PUBBLICI", "NUCLEI_SERVIZI_PRIVATI", "DONNE", "UOMINI",
            "ETA_MINORI", "ETA_18_29", "ETA_30_64", "ETA_DA_65",
            "DISABILITA", "PAESI_TERZI", "STRANIERI_MINORANZE", "SENZA_DIMORA");

    /** Attività quadrata di base: destinatari 3 + 2, fasce 1 + 1 + 2 + 1, «di cui» e nuclei entro i limiti. */
    private static final int[] BASE = {4, 1, 0, 3, 2, 1, 1, 2, 1, 0, 1, 1, 0};

    @Autowired
    private WebApplicationContext web;
    @Autowired
    private JdbcTemplate jdbc;
    /** Orologio dell'applicazione: il test calcola i trimestri con lo stesso istante di riferimento del servizio. */
    @Autowired
    private Clock orologio;
    /** Calendario del monitoraggio: sposta solo il trimestre «appena concluso», per una richiesta alla volta. */
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;

    private ClientHttp http;
    private final Map<UUID, MockHttpSession> sessioni = new HashMap<>();
    private final Map<MockHttpSession, Csrf> token = new HashMap<>();
    private boolean finestraIniziale;
    private String scadenzaIniziale;

    @BeforeEach
    void prepara() throws Exception {
        http = new ClientHttp(web);
        MockHttpServletResponse finestra = esegui(scenario.banco(), get(FINESTRA));
        assertThat(finestra.getStatus()).as("il Banco legge la finestra delle rettifiche").isEqualTo(200);
        finestraIniziale = JsonPath.read(finestra.getContentAsString(), "$.correzioniAbilitate");
        scadenzaIniziale = JsonPath.read(finestra.getContentAsString(), "$.scadenzaCorrezioni");
    }

    /** Rimette la finestra delle rettifiche degli operatori com'era prima del test. */
    @AfterEach
    void ripristinaFinestra() throws Exception {
        impostaFinestra(finestraIniziale, scadenzaIniziale);
    }

    // =================================================================================== C1 · compilazione

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = TipoErogatore.class, names = {"INTERNO_BANCO", "ESTERNO_PAGATO_BANCO"})
    @DisplayName("C1 · Il modulo mostra nome, cognome e codice fiscale del titolare; l'invio completo dà 201 e la "
            + "scheda riletta da titolare e Banco ha gli stessi valori")
    void compilazioneCompleta(TipoErogatore tipo) throws Exception {
        Account operatore = operatore(tipo);
        Map<String, String> anagrafica = anagraficaDelProfilo(operatore);

        MockHttpServletResponse modulo = apriModulo(operatore, SENZA_TOTALI);
        assertThat(modulo.getStatus()).isEqualTo(200);
        assertThat(JsonPath.<Object>read(modulo.getContentAsString(), "$.tipo")).isEqualTo("OPERATORE");
        assertThat(JsonPath.<Object>read(modulo.getContentAsString(), "$.anagrafica"))
                .as("il modulo propone l'anagrafica registrata dal Banco").isEqualTo(anagrafica);

        Map<String, Object> corpo = corpo(new int[] {6, 2, 3, 5, 4, 1, 2, 3, 3, 1, 2, 3, 0});
        imposta(corpo, "inquadramento.contratto", "PART_TIME_DETERMINATO");
        imposta(corpo, "inquadramento.livello", "D2");
        imposta(corpo, FIGURA, MEDIATORE);
        imposta(corpo, "inquadramento.costoOrario", new BigDecimal("23.45"));
        imposta(corpo, ORE, new BigDecimal("120.75"));
        MockHttpServletResponse inviata = invia(operatore, SENZA_TOTALI, corpo);
        assertThat(inviata.getStatus()).as(inviata.getContentAsString()).isEqualTo(201);
        String id = JsonPath.read(inviata.getContentAsString(), "$.id");
        assertThat(inviata.getHeader("Location")).as("Location della scheda creata").endsWith(SCHEDE + "/" + id);

        String delTitolare = leggiScheda(operatore, id);
        String delBanco = leggiScheda(scenario.banco(), id);
        assertThat(delBanco).as("titolare e Banco leggono la stessa scheda").isEqualTo(delTitolare);
        assertSchedaConDati(delBanco, corpo);
        assertThat(JsonPath.<Object>read(delBanco, "$.anagrafica"))
                .as("l'anagrafica è quella del titolare").isEqualTo(anagrafica);
        assertThat(((Number) JsonPath.read(delBanco, "$.versione")).intValue()).isEqualTo(1);
    }

    static Stream<Arguments> identitaNelCorpo() {
        return Stream.of(
                Arguments.of("oggetto anagrafica nel corpo", "anagrafica"),
                Arguments.of("nome, cognome e codice fiscale nel corpo", "campi"),
                Arguments.of("anagrafica dentro l'inquadramento", "inquadramento"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("identitaNelCorpo")
    @DisplayName("C1 · Un'identità aggiunta nel corpo non sostituisce quella del titolare: rifiuto senza scheda "
            + "oppure scheda con l'anagrafica del titolare")
    void identitaNelCorpoNonSostituisceIlTitolare(String caso, String dove) throws Exception {
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        Account altro = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        Map<String, String> titolare = anagraficaDelProfilo(operatore);
        Map<String, String> estranea = anagraficaDelProfilo(altro);

        Map<String, Object> corpo = corpo(BASE);
        switch (dove) {
            case "anagrafica" -> corpo.put("anagrafica", new LinkedHashMap<>(estranea));
            case "campi" -> corpo.putAll(estranea);
            default -> {
                @SuppressWarnings("unchecked")
                Map<String, Object> inquadramento = (Map<String, Object>) corpo.get("inquadramento");
                inquadramento.put("anagrafica", new LinkedHashMap<>(estranea));
            }
        }
        MockHttpServletResponse esito = invia(operatore, SENZA_TOTALI, corpo);

        if (esito.getStatus() == 201) {
            String id = JsonPath.read(esito.getContentAsString(), "$.id");
            assertThat(JsonPath.<Object>read(leggiScheda(scenario.banco(), id), "$.anagrafica"))
                    .as("la scheda registrata porta l'anagrafica del titolare, non quella del corpo")
                    .isEqualTo(titolare);
        } else {
            assertThat(esito.getStatus()).as("atteso un rifiuto 4xx oppure 201").isBetween(400, 499);
            assertNessunaScheda(operatore, SENZA_TOTALI);
        }
        assertNessunaScheda(altro, SENZA_TOTALI);
    }

    @ParameterizedTest(name = "{0} con livello {1}")
    @CsvSource({"FULL_TIME_INDETERMINATO, C3", "PART_TIME_INDETERMINATO, D1", "FULL_TIME_DETERMINATO, E1",
            "PART_TIME_DETERMINATO, E2"})
    @DisplayName("C1 · Ogni contratto da dipendente con un livello valido è accettato")
    void contrattoDaDipendenteConLivello(String contratto, String livello) throws Exception {
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        Map<String, Object> corpo = corpo(BASE);
        imposta(corpo, "inquadramento.contratto", contratto);
        imposta(corpo, "inquadramento.livello", livello);

        MockHttpServletResponse esito = invia(operatore, SENZA_TOTALI, corpo);

        assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(201);
        assertThat(JsonPath.<Object>read(esito.getContentAsString(), "$.inquadramento.contratto")).isEqualTo(contratto);
        assertThat(JsonPath.<Object>read(esito.getContentAsString(), "$.inquadramento.livello")).isEqualTo(livello);
    }

    @ParameterizedTest(name = "{0} senza livello: dipendente={1}")
    @CsvSource({"FULL_TIME_INDETERMINATO, true", "PART_TIME_INDETERMINATO, true", "FULL_TIME_DETERMINATO, true",
            "PART_TIME_DETERMINATO, true", "CO_CO_CO, false", "PRESTAZIONE_OPERA, false",
            "PRESTAZIONE_OCCASIONALE, false"})
    @DisplayName("C1 · Senza livello: 400 su inquadramento.livello per i contratti da dipendente, 201 per gli altri")
    void contrattoSenzaLivello(String contratto, boolean dipendente) throws Exception {
        Account operatore = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        Map<String, Object> corpo = corpo(BASE);
        imposta(corpo, "inquadramento.contratto", contratto);
        imposta(corpo, "inquadramento.livello", null);

        MockHttpServletResponse esito = invia(operatore, SENZA_TOTALI, corpo);

        if (dipendente) {
            assertRifiutoSoloSu(esito, 400, "inquadramento.livello");
            assertNessunaScheda(operatore, SENZA_TOTALI);
        } else {
            assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(201);
            assertThat(JsonPath.<Object>read(esito.getContentAsString(), "$.inquadramento.livello")).isNull();
        }
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource({"figure[0].figura, 6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001",
            "figure[0].figura, 6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0002",
            "figure[0].figura, 6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0003", "inquadramento.livello, C3",
            "inquadramento.livello, D1", "inquadramento.livello, D2", "inquadramento.livello, D3",
            "inquadramento.livello, E1", "inquadramento.livello, E2"})
    @DisplayName("C1 · Le 3 figure professionali iniziali dell'elenco e i 6 livelli sono accettati")
    void tipologieELivelliAccettati(String campo, String valore) throws Exception {
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        Map<String, Object> corpo = corpo(BASE);
        imposta(corpo, "inquadramento.contratto", "FULL_TIME_INDETERMINATO");
        imposta(corpo, "inquadramento.livello", "D3");
        imposta(corpo, campo, valore);

        MockHttpServletResponse esito = invia(operatore, SENZA_TOTALI, corpo);

        assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(201);
        assertThat(JsonPath.<Object>read(esito.getContentAsString(), "$." + campo)).isEqualTo(valore);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource({"figure[0].figura, 6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0099", "inquadramento.livello, F1",
            "inquadramento.contratto, TIROCINIO", "figure[0].figura, psicologo"})
    @DisplayName("C1 · Un valore fuori elenco è rifiutato sul proprio campo, senza scheda")
    void valoreFuoriElencoRifiutato(String campo, String valore) throws Exception {
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        Map<String, Object> corpo = corpo(BASE);
        imposta(corpo, "inquadramento.contratto", "FULL_TIME_INDETERMINATO");
        imposta(corpo, "inquadramento.livello", "D3");
        imposta(corpo, campo, valore);

        assertRifiutoSoloSu(invia(operatore, SENZA_TOTALI, corpo), 400, campo);
        assertNessunaScheda(operatore, SENZA_TOTALI);
    }

    @ParameterizedTest(name = "{0} = {1} → accettato: {2}")
    @CsvSource({"figure[0].ore, 0, true", "figure[0].ore, 0.01, true", "figure[0].ore, 2208, true",
            "figure[0].ore, 2208.01, false", "figure[0].ore, -0.01, false", "figure[0].ore, 1.125, false",
            "inquadramento.costoOrario, 0, true", "inquadramento.costoOrario, 9999.99, true",
            "inquadramento.costoOrario, 10000, false", "inquadramento.costoOrario, -0.01, false",
            "inquadramento.costoOrario, 18.505, false"})
    @DisplayName("C1 · Valori limite di ore (0-2.208) e costo orario (0-9.999,99), al massimo due decimali")
    void decimaliAiLimiti(String campo, String valore, boolean accettato) throws Exception {
        Account operatore = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        Map<String, Object> corpo = corpo(BASE);
        imposta(corpo, campo, new BigDecimal(valore));

        MockHttpServletResponse esito = invia(operatore, SENZA_TOTALI, corpo);

        if (accettato) {
            assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(201);
            String id = JsonPath.read(esito.getContentAsString(), "$.id");
            assertDecimale(new BigDecimal(valore), JsonPath.read(leggiScheda(operatore, id), "$." + campo));
        } else {
            assertRifiutoSoloSu(esito, 400, campo);
            assertNessunaScheda(operatore, SENZA_TOTALI);
        }
    }

    @Test
    @DisplayName("C1 · L'ultimo trimestre concluso (ora di Roma) è accettato; il trimestre in corso e uno futuro sono "
            + "rifiutati senza registrazione")
    void periodiDiInvio() throws Exception {
        LocalDate oggi = oggiARoma();
        try {
            verificaPeriodiDiInvio(oggi);
        } catch (AssertionError errore) {
            LocalDate dopo = oggiARoma();
            if (trimestre(dopo) == trimestre(oggi) && dopo.getYear() == oggi.getYear()) {
                throw errore;
            }
            // Il trimestre è cambiato durante la prova, con l'orologio dell'applicazione: si ripete con quello nuovo.
            // Ripiego temporaneo: va tolto quando il contesto comune avrà un Clock regolabile, rimandato a una PR
            // successiva (vedi la sezione sulle criticità rimandate nella descrizione della PR 525), che rende il test deterministico.
            verificaPeriodiDiInvio(dopo);
        }
    }

    /** Data di oggi a Roma secondo l'orologio dell'applicazione, lo stesso che decide quali trimestri sono conclusi. */
    private LocalDate oggiARoma() {
        return LocalDate.now(orologio.withZone(ROMA));
    }

    private static int trimestre(LocalDate data) {
        return (data.getMonthValue() - 1) / 3 + 1;
    }

    private void verificaPeriodiDiInvio(LocalDate oggi) throws Exception {
        int[] inCorso = {oggi.getYear(), trimestre(oggi)};
        int[] ultimoConcluso = inCorso[1] == 1 ? new int[] {inCorso[0] - 1, 4} : new int[] {inCorso[0], inCorso[1] - 1};
        int[] futuro = inCorso[1] == 4 ? new int[] {inCorso[0] + 1, 1} : new int[] {inCorso[0], inCorso[1] + 1};

        Account rifiutato = operatore(TipoErogatore.INTERNO_BANCO);
        for (int[] nonConcluso : List.of(inCorso, futuro)) {
            MockHttpServletResponse esito = invia(rifiutato, nonConcluso, corpo(BASE));
            assertThat(esito.getStatus()).as("trimestre " + nonConcluso[0] + "/" + nonConcluso[1]).isEqualTo(400);
        }
        assertThat(totaleMie(rifiutato)).as("nessuna scheda per trimestri non conclusi").isEqualTo(0);

        Account accettato = operatore(TipoErogatore.INTERNO_BANCO);
        MockHttpServletResponse esito = invia(accettato, ultimoConcluso, corpo(BASE));
        assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(201);
        assertThat((int) JsonPath.read(esito.getContentAsString(), "$.trimestre.anno")).isEqualTo(ultimoConcluso[0]);
        assertThat((int) JsonPath.read(esito.getContentAsString(), "$.trimestre.numero")).isEqualTo(ultimoConcluso[1]);
    }

    @Test
    @DisplayName("C1 · Un secondo invio per lo stesso trimestre dà 409 e la prima scheda resta invariata")
    void secondoInvioStessoTrimestre() throws Exception {
        Account operatore = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        String id = inviaOk(operatore, SENZA_TOTALI, corpo(BASE));
        String prima = leggiScheda(operatore, id);

        MockHttpServletResponse secondo = invia(operatore, SENZA_TOTALI, corpo(new int[] {9, 9, 9, 8, 1, 2, 2, 2, 3,
                1, 1, 1, 1}));

        assertThat(secondo.getStatus()).as(secondo.getContentAsString()).isEqualTo(409);
        assertThat(leggiScheda(operatore, id)).as("la prima scheda non cambia").isEqualTo(prima);
        assertThat(totaleMie(operatore)).isEqualTo(1);
    }

    @Test
    @DisplayName("C1 · Un operatore senza richieste, OPT o misure collegate invia regolarmente (attività fuori da PICUS)")
    void attivitaFuoriDaPicus() throws Exception {
        // operatore appena creato: nessuna misura abilitata, nessuna richiesta né OPT collegata
        Account operatore = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        Map<String, Object> corpo = corpo(new int[] {12, 5, 4, 10, 8, 3, 4, 6, 5, 2, 3, 4, 1});

        MockHttpServletResponse esito = invia(operatore, SENZA_TOTALI, corpo);

        assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(201);
        assertSchedaConDati(esito.getContentAsString(), corpo);
    }

    @Test
    @DisplayName("C1 · Profilo senza codice fiscale: il modulo si apre, l'invio dà 409 con l'indicazione del codice "
            + "fiscale e nessuna scheda; aggiunto il codice, lo stesso corpo è accettato")
    void profiloSenzaCodiceFiscale() throws Exception {
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        jdbc.update("update utenze_profili_operatore set codice_fiscale = null where account_id = ?", operatore.id());

        MockHttpServletResponse modulo = apriModulo(operatore, SENZA_TOTALI);
        assertThat(modulo.getStatus()).as("il modulo si apre anche senza codice fiscale").isEqualTo(200);
        assertThat(JsonPath.<Object>read(modulo.getContentAsString(), "$.anagrafica.codiceFiscale")).isNull();

        Map<String, Object> corpo = corpo(BASE);
        MockHttpServletResponse rifiutato = invia(operatore, SENZA_TOTALI, corpo);
        assertThat(rifiutato.getStatus()).as(rifiutato.getContentAsString()).isEqualTo(409);
        String messaggio = JsonPath.read(rifiutato.getContentAsString(), "$.messaggio");
        assertThat(messaggio.toLowerCase(Locale.ROOT))
                .as("il messaggio deve indicare il codice fiscale: " + messaggio).contains("codice fiscale");
        assertNessunaScheda(operatore, SENZA_TOTALI);

        jdbc.update("update utenze_profili_operatore set codice_fiscale = ? where account_id = ?",
                codiceFiscale(), operatore.id());
        MockHttpServletResponse accettato = invia(operatore, SENZA_TOTALI, corpo);
        assertThat(accettato.getStatus())
                .as("controllo positivo: con il codice lo stesso corpo è accettato").isEqualTo(201);
    }

    @Test
    @DisplayName("C1 · Una scheda inviata prima resta leggibile, con il codice fiscale dell'invio, anche se poi il "
            + "profilo non ha più il codice")
    void schedaLeggibileSenzaCodiceNelProfilo() throws Exception {
        Account operatore = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        String codice = anagraficaDelProfilo(operatore).get("codiceFiscale");
        String id = inviaOk(operatore, SENZA_TOTALI, corpo(BASE));

        jdbc.update("update utenze_profili_operatore set codice_fiscale = null where account_id = ?", operatore.id());

        for (Account lettore : List.of(operatore, scenario.banco())) {
            assertThat(JsonPath.<Object>read(leggiScheda(lettore, id), "$.anagrafica.codiceFiscale")).isEqualTo(codice);
            MockHttpServletResponse excel = esito(lettore, get(SCHEDE + "/" + id + "/excel"));
            assertThat(excel.getStatus()).isEqualTo(200);
            assertThat(testoExcel(excel.getContentAsByteArray())).as("il codice resta nell'Excel").contains(codice);
        }
    }

    // =================================================================================== C2 · quadrature

    @ParameterizedTest(name = "fasce d''età con somma {0} rispetto a donne + uomini")
    @ValueSource(ints = {-1, 1})
    @DisplayName("C2 · Fasce d'età che non fanno donne + uomini: 400 su attivita.eta; la scheda quadrata è accettata")
    void quadraturaEta(int scarto) throws Exception {
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        int[] numeri = BASE.clone();
        numeri[7] += scarto;

        assertRifiutoSoloSu(invia(operatore, SENZA_TOTALI, corpo(numeri)), 400, "attivita.eta");
        assertNessunaScheda(operatore, SENZA_TOTALI);
        assertThat(invia(operatore, SENZA_TOTALI, corpo(BASE)).getStatus())
                .as("la scheda quadrata è accettata").isEqualTo(201);
    }

    static Stream<Arguments> limitiDiCuiENuclei() {
        List<Arguments> casi = new ArrayList<>();
        for (int indice : new int[] {9, 10, 11, 12, 1, 2}) {
            casi.add(Arguments.of(CAMPI.get(indice), indice, 0));
            casi.add(Arguments.of(CAMPI.get(indice), indice, 1));
        }
        return casi.stream();
    }

    @ParameterizedTest(name = "{0} = limite + {2}")
    @MethodSource("limitiDiCuiENuclei")
    @DisplayName("C2 · Ogni «di cui» fino ai destinatari e ogni nucleo accompagnato fino agli incontrati è accettato; "
            + "uno in più è rifiutato sul proprio campo")
    void limitiDiCuiENuclei(String campo, int indice, int oltre) throws Exception {
        Account operatore = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        int[] numeri = {20, 2, 3, 6, 4, 1, 2, 4, 3, 1, 2, 3, 1};
        int limite = indice <= 2 ? numeri[0] : numeri[3] + numeri[4];
        numeri[indice] = limite + oltre;

        MockHttpServletResponse esito = invia(operatore, SENZA_TOTALI, corpo(numeri));

        if (oltre == 0) {
            assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(201);
            assertThat((int) JsonPath.read(esito.getContentAsString(), "$." + campo)).isEqualTo(limite);
        } else {
            assertRifiutoSoloSu(esito, 400, campo);
            assertNessunaScheda(operatore, SENZA_TOTALI);
        }
    }

    @Test
    @DisplayName("C2 · Sovrapposizioni legittime: «di cui» con somma oltre i destinatari e accompagnati pubblici + "
            + "privati oltre gli incontrati, ciascuno entro il limite, sono accettati")
    void sovrapposizioniLegittime() throws Exception {
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        // destinatari 5; «di cui» 5 + 4 + 5 + 3 = 17; nuclei incontrati 4, accompagnati 4 + 3 = 7
        int[] numeri = {4, 4, 3, 3, 2, 1, 1, 2, 1, 5, 4, 5, 3};

        MockHttpServletResponse esito = invia(operatore, SENZA_TOTALI, corpo(numeri));

        assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(201);
        assertAttivita(esito.getContentAsString(), numeri);
    }

    @Test
    @DisplayName("C2 · Errori contemporanei in gruppi diversi sono segnalati tutti insieme, ciascuno sul proprio campo")
    void erroriContemporanei() throws Exception {
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        // età 1+1+2+2 = 6 su 5 destinatari; paesi terzi 6 su 5; servizi privati 5 su 4 incontrati
        Map<String, Object> corpo = corpo(new int[] {4, 1, 5, 3, 2, 1, 1, 2, 2, 0, 6, 1, 0});
        imposta(corpo, ORE, new BigDecimal("2500"));
        imposta(corpo, "inquadramento.costoOrario", new BigDecimal("12.345"));
        imposta(corpo, "inquadramento.contratto", "FULL_TIME_DETERMINATO");
        imposta(corpo, "inquadramento.livello", null);

        MockHttpServletResponse esito = invia(operatore, SENZA_TOTALI, corpo);

        assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(400);
        assertThat(campiErrore(esito)).containsOnlyKeys("attivita.eta", "attivita.diCui.paesiTerzi",
                "attivita.nuclei.serviziPrivati", ORE, "inquadramento.costoOrario", "inquadramento.livello");
        assertNessunaScheda(operatore, SENZA_TOTALI);
    }

    @Test
    @DisplayName("C2 · Una scheda con tutti i numeri a zero è accettata e riletta con 0, non vuoti")
    void tuttiZero() throws Exception {
        Account operatore = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        int[] zeri = new int[13];

        String id = inviaOk(operatore, SENZA_TOTALI, corpo(zeri));

        assertAttivita(leggiScheda(operatore, id), zeri);
    }

    static Stream<Arguments> numeriOmessi() {
        return CAMPI.stream().map(Arguments::of);
    }

    @ParameterizedTest(name = "{0} omesso")
    @MethodSource("numeriOmessi")
    @DisplayName("C2 · Un numero omesso non diventa zero: 400 sul suo campo e nessuna scheda")
    void numeroOmesso(String campo) throws Exception {
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        Map<String, Object> corpo = corpo(BASE);
        rimuovi(corpo, campo);

        MockHttpServletResponse esito = invia(operatore, SENZA_TOTALI, corpo);

        assertRifiutoSoloSu(esito, 400, campo);
        assertNessunaScheda(operatore, SENZA_TOTALI);
    }

    @Test
    @DisplayName("C2 · 999.999 è accettato in una scheda quadrata")
    void numeroMassimo() throws Exception {
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        int m = 999_999;
        int[] numeri = {m, m, m, m, 0, m, 0, 0, 0, m, m, m, m};

        MockHttpServletResponse esito = invia(operatore, SENZA_TOTALI, corpo(numeri));

        assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(201);
        assertAttivita(esito.getContentAsString(), numeri);
    }

    @ParameterizedTest(name = "senzaDimora = {0}")
    @ValueSource(strings = {"1000000", "-1", "1.5"})
    @DisplayName("C2 · 1.000.000, un negativo e un decimale sono rifiutati sul campo, senza scheda")
    void numeroNonValido(String valore) throws Exception {
        Account operatore = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        Map<String, Object> corpo = corpo(BASE);
        imposta(corpo, "attivita.diCui.senzaDimora", new BigDecimal(valore));

        MockHttpServletResponse esito = invia(operatore, SENZA_TOTALI, corpo);

        assertRifiutoSoloSu(esito, 400, "attivita.diCui.senzaDimora");
        assertNessunaScheda(operatore, SENZA_TOTALI);
    }

    @Test
    @DisplayName("C2 · «65 anni e più» resta distinta da 30-64 nella scheda e nei totali")
    void sessantacinqueAnniDistinti() throws Exception {
        int[] trimestre = {2003, 1};
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        int[] numeri = {2, 0, 0, 6, 4, 0, 0, 7, 3, 0, 0, 0, 0};

        String id = inviaOk(operatore, trimestre, corpo(numeri));

        String scheda = leggiScheda(scenario.banco(), id);
        assertThat((int) JsonPath.read(scheda, "$.attivita.eta.da30a64")).isEqualTo(7);
        assertThat((int) JsonPath.read(scheda, "$.attivita.eta.da65")).isEqualTo(3);
        String quadro = riepilogo(trimestre);
        assertThat(voce(quadro, "operatori", "ETA_30_64")).isEqualTo(7L);
        assertThat(voce(quadro, "operatori", "ETA_DA_65")).isEqualTo(3L);
    }

    @Test
    @DisplayName("C2 · Nuclei e destinatari molto diversi restano distinti in scheda e riepilogo, senza vincoli "
            + "reciproci (più nuclei che destinatari)")
    void nucleiEDestinatariDistinti() throws Exception {
        int[] trimestre = {2003, 2};
        Account operatore = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        int[] numeri = {500, 3, 250, 2, 1, 1, 1, 1, 0, 0, 0, 0, 0};

        String id = inviaOk(operatore, trimestre, corpo(numeri));

        assertAttivita(leggiScheda(scenario.banco(), id), numeri);
        assertVociOperatori(riepilogo(trimestre), numeri);
    }

    // =================================================================================== C3 · Banco

    @Test
    @DisplayName("C3 · Schede dello stesso operatore in due trimestri: ciascun trimestre mostra solo la propria in "
            + "invii, dettaglio e totali")
    void dueTrimestriSeparati() throws Exception {
        int[] primo = {2004, 1};
        int[] secondo = {2004, 2};
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        int[] numeriPrimo = {10, 3, 2, 7, 5, 1, 2, 6, 3, 1, 2, 3, 4};
        int[] numeriSecondo = {31, 9, 8, 13, 17, 4, 7, 11, 8, 5, 6, 7, 9};
        Map<String, Object> corpoPrimo = corpo(numeriPrimo);
        imposta(corpoPrimo, ORE, new BigDecimal("15"));
        Map<String, Object> corpoSecondo = corpo(numeriSecondo);
        imposta(corpoSecondo, ORE, new BigDecimal("40"));

        String idPrimo = inviaOk(operatore, primo, corpoPrimo);
        String idSecondo = inviaOk(operatore, secondo, corpoSecondo);

        for (var caso : List.of(Map.entry(primo, Map.entry(idPrimo, numeriPrimo)),
                Map.entry(secondo, Map.entry(idSecondo, numeriSecondo)))) {
            int[] trimestre = caso.getKey();
            String id = caso.getValue().getKey();
            int[] numeri = caso.getValue().getValue();
            List<Map<String, Object>> righe = righeInviate(trimestre, "operatori", operatore);
            assertThat(righe).as("una sola riga dell'operatore nel trimestre").hasSize(1);
            assertThat(righe.get(0).get("schedaId")).as("il trimestre mostra la propria scheda").isEqualTo(id);
            String dettaglio = leggiScheda(scenario.banco(), id);
            assertThat((int) JsonPath.read(dettaglio, "$.trimestre.anno")).isEqualTo(trimestre[0]);
            assertThat((int) JsonPath.read(dettaglio, "$.trimestre.numero")).isEqualTo(trimestre[1]);
            String quadro = riepilogo(trimestre);
            assertThat(numero(quadro, "$.operatori.ricevute")).isEqualTo(1L);
            assertVociOperatori(quadro, numeri);
        }
        assertDecimale(new BigDecimal("15"), figura(riepilogo(primo), "Psicologo").get("ore"));
        assertDecimale(new BigDecimal("40"), figura(riepilogo(secondo), "Psicologo").get("ore"));
    }

    @Test
    @DisplayName("C3 · Due psicologi (interno ed esterno), un'assistente sociale esterna e due OPT nello stesso "
            + "trimestre: ogni voce dei totali è la somma delle schede, separata fra operatori e OPT; ore e costo per "
            + "figura professionale sommano le schede della stessa figura (costo = Σ ore × costo orario)")
    void totaliDiInternoEsternoEOpt() throws Exception {
        int[] trimestre = {2005, 1};
        Account interno = operatore(TipoErogatore.INTERNO_BANCO);
        Account esterno = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        Account secondoPsicologo = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        Account opt = scenario.opt(ScenarioAccessi.COMUNE_RICHIESTA);
        Account secondaOpt = scenario.opt(ScenarioAccessi.COMUNE_RICHIESTA);
        // Ogni scheda ha numeri propri, diversi da quelli di tutte le altre e quadrati; anche le somme di ogni voce
        // sono diverse fra loro, così uno scambio di voci, una somma mancante o un massimo al posto della somma emergono.
        int[] numeriInterno = {40, 11, 7, 23, 19, 5, 8, 17, 12, 3, 9, 13, 2};
        int[] numeriEsterno = {101, 37, 29, 61, 53, 14, 26, 41, 33, 22, 15, 7, 4};
        int[] numeriSecondoPsicologo = {58, 24, 31, 47, 43, 10, 20, 35, 25, 28, 16, 21, 1};
        int[] numeriOpt = {307, 211, 97, 151, 163, 45, 71, 102, 96, 18, 27, 36, 39};
        int[] numeriSecondaOpt = {88, 62, 63, 77, 68, 30, 32, 34, 49, 64, 66, 69, 74};

        Map<String, Object> corpoInterno = corpo(numeriInterno);
        imposta(corpoInterno, FIGURA, PSICOLOGO);
        imposta(corpoInterno, ORE, new BigDecimal("12.5"));
        imposta(corpoInterno, "inquadramento.costoOrario", new BigDecimal("20.40"));
        Map<String, Object> corpoEsterno = corpo(numeriEsterno);
        imposta(corpoEsterno, FIGURA, ASSISTENTE_SOCIALE);
        imposta(corpoEsterno, ORE, new BigDecimal("7.25"));
        imposta(corpoEsterno, "inquadramento.costoOrario", new BigDecimal("32"));
        Map<String, Object> corpoSecondoPsicologo = corpo(numeriSecondoPsicologo);
        imposta(corpoSecondoPsicologo, FIGURA, PSICOLOGO);
        imposta(corpoSecondoPsicologo, ORE, new BigDecimal("3"));
        imposta(corpoSecondoPsicologo, "inquadramento.costoOrario", new BigDecimal("10"));
        inviaOk(interno, trimestre, corpoInterno);
        inviaOk(esterno, trimestre, corpoEsterno);
        inviaOk(secondoPsicologo, trimestre, corpoSecondoPsicologo);
        inviaOk(opt, trimestre, corpoOpt(numeriOpt));
        inviaOk(secondaOpt, trimestre, corpoOpt(numeriSecondaOpt));

        String quadro = riepilogo(trimestre);
        assertThat(numero(quadro, "$.operatori.ricevute")).isEqualTo(3L);
        assertThat(numero(quadro, "$.opt.ricevute")).isEqualTo(2L);
        int[] operatori = new int[13];
        for (int i = 0; i < 13; i++) {
            operatori[i] = numeriInterno[i] + numeriEsterno[i] + numeriSecondoPsicologo[i];
        }
        assertVociOperatori(quadro, operatori);
        for (int i = 0; i < 13; i++) {
            assertThat(voce(quadro, "opt", VOCI.get(i)))
                    .as("OPT · " + VOCI.get(i)).isEqualTo(numeriOpt[i] + numeriSecondaOpt[i]);
        }

        // 12,5 ore × 20,40 € + 3 ore × 10 € = 255 € + 30 €
        Map<String, Object> psicologo = figura(quadro, "Psicologo");
        assertThat(((Number) psicologo.get("schede")).longValue()).isEqualTo(2L);
        assertDecimale(new BigDecimal("15.5"), psicologo.get("ore"));
        assertDecimale(new BigDecimal("285.00"), psicologo.get("costo"));
        Map<String, Object> assistente = figura(quadro, "Assistente sociale");
        assertThat(((Number) assistente.get("schede")).longValue()).isEqualTo(1L);
        assertDecimale(new BigDecimal("7.25"), assistente.get("ore"));
        assertDecimale(new BigDecimal("232.00"), assistente.get("costo"));
        Map<String, Object> mediatore = figura(quadro, "Mediatore socio culturale");
        assertThat(((Number) mediatore.get("schede")).longValue()).isEqualTo(0L);
        assertDecimale(BigDecimal.ZERO, mediatore.get("ore"));
        assertDecimale(BigDecimal.ZERO, mediatore.get("costo"));
    }

    @Test
    @DisplayName("C3 · Un trimestre senza schede ha ricevute 0 e voci a 0, senza dati dei trimestri vicini")
    void trimestreSenzaSchede() throws Exception {
        int[] vuoto = {2006, 3};
        inviaOk(operatore(TipoErogatore.INTERNO_BANCO), new int[] {2006, 2}, corpo(BASE));
        inviaOk(operatore(TipoErogatore.ESTERNO_PAGATO_BANCO), new int[] {2006, 4}, corpo(BASE));
        inviaOk(scenario.opt(ScenarioAccessi.COMUNE_RICHIESTA), new int[] {2006, 4}, corpoOpt(BASE));

        String quadro = riepilogo(vuoto);

        assertThat(numero(quadro, "$.operatori.ricevute")).isEqualTo(0L);
        assertThat(numero(quadro, "$.opt.ricevute")).isEqualTo(0L);
        for (String voce : VOCI) {
            assertThat(voce(quadro, "operatori", voce)).as("operatori · " + voce).isEqualTo(0L);
            assertThat(voce(quadro, "opt", voce)).as("OPT · " + voce).isEqualTo(0L);
        }
        for (String nome : List.of("Assistente sociale", "Psicologo", "Mediatore socio culturale")) {
            Map<String, Object> riga = figura(quadro, nome);
            assertThat(((Number) riga.get("schede")).longValue()).as(nome).isEqualTo(0L);
            assertDecimale(BigDecimal.ZERO, riga.get("ore"));
            assertDecimale(BigDecimal.ZERO, riga.get("costo"));
        }
        for (String tipo : List.of("operatori", "opt")) {
            MockHttpServletResponse invii = esito(scenario.banco(), get(invii(vuoto, tipo, "inviate")));
            assertThat(numero(invii.getContentAsString(), "$.totale")).as("nessun invio " + tipo).isEqualTo(0L);
        }
    }

    @Test
    @DisplayName("C3 · Rettifica a finestra aperta: totali con i soli valori nuovi, ricevute 1, una sola riga per "
            + "l'operatore")
    void rettificaAFinestraAperta() throws Exception {
        int[] trimestre = {2007, 1};
        Account operatore = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        String id = inviaOk(operatore, trimestre, corpo(new int[] {10, 2, 3, 5, 4, 1, 2, 3, 3, 1, 2, 3, 4}));
        impostaFinestra(true, null);
        int[] nuovi = {27, 13, 6, 18, 11, 4, 9, 10, 6, 7, 5, 8, 2};

        MockHttpServletResponse rettifica = rettifica(operatore, id, 1, corpo(nuovi));

        assertThat(rettifica.getStatus()).as(rettifica.getContentAsString()).isEqualTo(200);
        assertThat((int) JsonPath.read(rettifica.getContentAsString(), "$.versione")).isEqualTo(2);
        assertThat(JsonPath.<Object>read(rettifica.getContentAsString(), "$.rettificataIl")).isNotNull();
        String quadro = riepilogo(trimestre);
        assertThat(numero(quadro, "$.operatori.ricevute")).as("la rettifica non è una seconda scheda").isEqualTo(1L);
        assertVociOperatori(quadro, nuovi);
        List<Map<String, Object>> righe = righeInviate(trimestre, "operatori", operatore);
        assertThat(righe).as("una sola riga per l'operatore").hasSize(1);
        assertThat(righe.get(0).get("schedaId")).isEqualTo(id);
        assertThat(righe.get(0).get("rettificataIl")).isNotNull();
    }

    @Test
    @DisplayName("C3 · Una rettifica che cambia figura professionale sposta ore e costo, senza lasciarli nella "
            + "precedente")
    void rettificaCambiaTipologia() throws Exception {
        int[] trimestre = {2007, 2};
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        Map<String, Object> prima = corpo(BASE);
        imposta(prima, FIGURA, PSICOLOGO);
        imposta(prima, ORE, new BigDecimal("10"));
        imposta(prima, "inquadramento.costoOrario", new BigDecimal("20"));
        String id = inviaOk(operatore, trimestre, prima);
        impostaFinestra(true, null);
        Map<String, Object> dopo = corpo(BASE);
        imposta(dopo, FIGURA, MEDIATORE);
        imposta(dopo, ORE, new BigDecimal("5"));
        imposta(dopo, "inquadramento.costoOrario", new BigDecimal("30"));

        assertThat(rettifica(operatore, id, 1, dopo).getStatus()).isEqualTo(200);

        String quadro = riepilogo(trimestre);
        Map<String, Object> psicologo = figura(quadro, "Psicologo");
        assertThat(((Number) psicologo.get("schede")).longValue()).isEqualTo(0L);
        assertDecimale(BigDecimal.ZERO, psicologo.get("ore"));
        assertDecimale(BigDecimal.ZERO, psicologo.get("costo"));
        Map<String, Object> mediatore = figura(quadro, "Mediatore socio culturale");
        assertThat(((Number) mediatore.get("schede")).longValue()).isEqualTo(1L);
        assertDecimale(new BigDecimal("5"), mediatore.get("ore"));
        assertDecimale(new BigDecimal("150"), mediatore.get("costo"));
    }

    enum RettificaRifiutata { NON_QUADRATA, VERSIONE_SUPERATA, FINESTRA_CHIUSA }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RettificaRifiutata.class)
    @DisplayName("C3 · Rettifica non quadrata, da una versione superata o a finestra chiusa: rifiutata, scheda e "
            + "totali invariati")
    void rettificaRifiutata(RettificaRifiutata caso) throws Exception {
        int[] trimestre = {2008, caso.ordinal() + 1};
        Account operatore = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        String id = inviaOk(operatore, trimestre, corpo(new int[] {8, 3, 1, 4, 6, 2, 3, 4, 1, 1, 2, 1, 0}));
        impostaFinestra(true, null);
        int versione = 1;
        if (caso == RettificaRifiutata.VERSIONE_SUPERATA) {
            assertThat(rettifica(operatore, id, 1, corpo(BASE)).getStatus()).isEqualTo(200);
        }
        if (caso == RettificaRifiutata.FINESTRA_CHIUSA) {
            impostaFinestra(false, null);
        }
        int[] tentativo = {14, 5, 2, 9, 3, 1, 3, 5, 3, 2, 1, 1, 1};
        if (caso == RettificaRifiutata.NON_QUADRATA) {
            tentativo[8] += 1;
        }
        String schedaPrima = leggiScheda(operatore, id);
        String quadroPrima = riepilogo(trimestre);

        MockHttpServletResponse esito = rettifica(operatore, id, versione, corpo(tentativo));

        if (caso == RettificaRifiutata.NON_QUADRATA) {
            assertRifiutoSoloSu(esito, 400, "attivita.eta");
        } else {
            assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(409);
        }
        assertThat(leggiScheda(operatore, id)).as("scheda invariata").isEqualTo(schedaPrima);
        assertThat(riepilogo(trimestre)).as("totali invariati").isEqualTo(quadroPrima);
    }

    @Test
    @DisplayName("C3 · Profilo modificato dopo l'invio: la scheda conserva nome e cognome originali in JSON ed Excel, "
            + "per titolare e Banco, anche dopo una rettifica; il modulo di un nuovo trimestre mostra quelli nuovi")
    void profiloModificatoDopoInvio() throws Exception {
        int[] trimestre = {2009, 1};
        Account operatore = operatore(TipoErogatore.INTERNO_BANCO);
        Map<String, String> originale = anagraficaDelProfilo(operatore);
        String id = inviaOk(operatore, trimestre, corpo(BASE));
        String nuovoNome = "Nuovo" + sigla(UUID.randomUUID());
        String nuovoCognome = "Cambiato" + sigla(UUID.randomUUID());

        MockHttpServletResponse profilo = esegui(operatore, put(PROFILO).contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("nome", nuovoNome, "cognome", nuovoCognome))));
        assertThat(profilo.getStatus()).as(profilo.getContentAsString()).isEqualTo(200);

        assertAnagraficaOriginale(operatore, id, originale, nuovoNome, nuovoCognome);
        impostaFinestra(true, null);
        assertThat(rettifica(operatore, id, 1, corpo(new int[] {5, 1, 1, 2, 2, 1, 1, 1, 1, 0, 0, 0, 0}))
                .getStatus()).isEqualTo(200);
        assertAnagraficaOriginale(operatore, id, originale, nuovoNome, nuovoCognome);

        String modulo = apriModulo(operatore, new int[] {2009, 2}).getContentAsString();
        assertThat(JsonPath.<Object>read(modulo, "$.anagrafica.nome")).isEqualTo(nuovoNome);
        assertThat(JsonPath.<Object>read(modulo, "$.anagrafica.cognome")).isEqualTo(nuovoCognome);
    }

    // =================================================================================== C4 · accessi

    enum Attore { OPT, ALTRO_INTERNO, ALTRO_ESTERNO }

    enum Operazione { DETTAGLIO, EXCEL, RETTIFICA }

    static Stream<Arguments> attoriPerOperazioni() {
        List<Arguments> casi = new ArrayList<>();
        for (Attore attore : Attore.values()) {
            for (Operazione operazione : Operazione.values()) {
                casi.add(Arguments.of(attore, operazione));
            }
        }
        return casi.stream();
    }

    @ParameterizedTest(name = "{0} × {1}")
    @MethodSource("attoriPerOperazioni")
    @DisplayName("C4 · Su una scheda altrui OPT e altri operatori ricevono 403 a corpo vuoto e la scheda resta "
            + "invariata")
    void schedaAltruiNegata(Attore attore, Operazione operazione) throws Exception {
        Account titolare = operatore(TipoErogatore.INTERNO_BANCO);
        String id = inviaOk(titolare, new int[] {2010, 1}, corpo(BASE));
        impostaFinestra(true, null);
        Account estraneo = estraneo(attore);
        String prima = leggiScheda(titolare, id);

        MockHttpServletResponse esito = switch (operazione) {
            case DETTAGLIO -> esito(estraneo, get(SCHEDE + "/" + id));
            case EXCEL -> esito(estraneo, get(SCHEDE + "/" + id + "/excel"));
            case RETTIFICA -> rettifica(estraneo, id, 1, attore == Attore.OPT ? corpoOpt(BASE) : corpo(BASE));
        };

        assertDiniegoSenzaCorpo(esito);
        assertThat(leggiScheda(titolare, id)).as("la scheda resta invariata").isEqualTo(prima);
    }

    @Test
    @DisplayName("C4 · Controllo positivo: titolare e Banco leggono dettaglio ed Excel della scheda")
    void titolareEBancoLeggono() throws Exception {
        Account titolare = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        String id = inviaOk(titolare, new int[] {2010, 2}, corpo(BASE));

        for (Account lettore : List.of(titolare, scenario.banco())) {
            assertThat(esito(lettore, get(SCHEDE + "/" + id)).getStatus()).isEqualTo(200);
            MockHttpServletResponse excel = esito(lettore, get(SCHEDE + "/" + id + "/excel"));
            assertThat(excel.getStatus()).isEqualTo(200);
            assertThat(excel.getContentAsByteArray()).as("Excel non vuoto").isNotEmpty();
        }
    }

    enum RottaBanco { RIEPILOGO, INVII, TOTALI_XLSX, SCHEDE_ZIP, ANNI }

    enum Chiamante { OPT, INTERNO, ESTERNO, BANCO, ANONIMO }

    static Stream<Arguments> rotteBancoPerChiamante() {
        List<Arguments> casi = new ArrayList<>();
        for (RottaBanco rotta : RottaBanco.values()) {
            for (Chiamante chiamante : Chiamante.values()) {
                casi.add(Arguments.of(rotta, chiamante));
            }
        }
        return casi.stream();
    }

    @ParameterizedTest(name = "{0} · {1}")
    @MethodSource("rotteBancoPerChiamante")
    @DisplayName("C4 · Riepilogo, invii, totali.xlsx, schede.zip e anni: 200 al Banco, 403 a corpo vuoto a OPT e "
            + "operatori, 401 a corpo vuoto senza Location senza accesso")
    void rotteDelBanco(RottaBanco rotta, Chiamante chiamante) throws Exception {
        int[] trimestre = {2011, 2};
        String percorso = switch (rotta) {
            case RIEPILOGO -> TRIMESTRI + "/2011/2";
            case INVII -> invii(trimestre, "operatori", "tutti");
            case TOTALI_XLSX -> TRIMESTRI + "/2011/2/totali.xlsx";
            case SCHEDE_ZIP -> TRIMESTRI + "/2011/2/schede.zip";
            case ANNI -> TRIMESTRI;
        };
        http.richiediEndpointConsegnato(get(percorso));

        MockHttpServletResponse esito = switch (chiamante) {
            case OPT -> esito(scenario.opt(ScenarioAccessi.COMUNE_RICHIESTA), get(percorso));
            case INTERNO -> esito(operatore(TipoErogatore.INTERNO_BANCO), get(percorso));
            case ESTERNO -> esito(operatore(TipoErogatore.ESTERNO_PAGATO_BANCO), get(percorso));
            case BANCO -> esito(scenario.banco(), get(percorso));
            case ANONIMO -> http.esegui(get(percorso).session(http.sessioneAnonima().sessione())
                    .accept(MediaType.APPLICATION_JSON, MediaType.ALL));
        };

        switch (chiamante) {
            case BANCO -> assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(200);
            case ANONIMO -> assertNonAutenticatoSenzaDati(esito);
            default -> assertDiniegoSenzaCorpo(esito);
        }
    }

    @Test
    @DisplayName("C4 · /mie contiene solo le schede del richiedente")
    void mieSoloProprie() throws Exception {
        Account primo = operatore(TipoErogatore.INTERNO_BANCO);
        Account secondo = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        String a1 = inviaOk(primo, new int[] {2011, 3}, corpo(BASE));
        String a2 = inviaOk(primo, new int[] {2011, 4}, corpo(BASE));
        String b1 = inviaOk(secondo, new int[] {2011, 3}, corpo(BASE));

        String miePrimo = esito(primo, get(SCHEDE + "/mie?dimensione=100")).getContentAsString();
        String mieSecondo = esito(secondo, get(SCHEDE + "/mie?dimensione=100")).getContentAsString();

        assertThat(Set.copyOf(JsonPath.<List<String>>read(miePrimo, "$.elementi[*].id"))).isEqualTo(Set.of(a1, a2));
        assertThat(numero(miePrimo, "$.totale")).isEqualTo(2L);
        assertThat(Set.copyOf(JsonPath.<List<String>>read(mieSecondo, "$.elementi[*].id"))).isEqualTo(Set.of(b1));
        assertThat(numero(mieSecondo, "$.totale")).isEqualTo(1L);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Attore.class)
    @DisplayName("C4 · Una scheda inesistente e una altrui danno la stessa risposta a chi non è autorizzato")
    void inesistenteEAltruiIndistinguibili(Attore attore) throws Exception {
        Account titolare = operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        String altrui = inviaOk(titolare, new int[] {2012, 1}, corpo(BASE));
        String inesistente = UUID.randomUUID().toString();
        Account estraneo = estraneo(attore);

        for (String suffisso : List.of("", "/excel")) {
            MockHttpServletResponse suAltrui = esito(estraneo, get(SCHEDE + "/" + altrui + suffisso));
            MockHttpServletResponse suInesistente = esito(estraneo, get(SCHEDE + "/" + inesistente + suffisso));
            assertThat(suAltrui.getStatus()).as("la scheda altrui non si legge").isNotEqualTo(200);
            assertThat(suInesistente.getStatus()).as("stesso stato" + suffisso).isEqualTo(suAltrui.getStatus());
            assertThat(suInesistente.getContentAsString())
                    .as("stesso corpo" + suffisso).isEqualTo(suAltrui.getContentAsString());
        }
    }

    static Stream<Arguments> dashboardNegate() {
        return Stream.of(
                Arguments.of("/banco/dashboard", Chiamante.OPT),
                Arguments.of("/banco/dashboard", Chiamante.INTERNO),
                Arguments.of("/banco/dashboard", Chiamante.ESTERNO),
                Arguments.of("/operatore/dashboard", Chiamante.OPT),
                Arguments.of("/opt/dashboard", Chiamante.INTERNO),
                Arguments.of("/opt/dashboard", Chiamante.ESTERNO));
    }

    @ParameterizedTest(name = "{1} su {0}")
    @MethodSource("dashboardNegate")
    @DisplayName("C4 · OPT e operatori non aprono la dashboard del Banco né quella dell'altro ruolo")
    void dashboardAltruiNegata(String pagina, Chiamante chiamante) throws Exception {
        Account account = switch (chiamante) {
            case OPT -> scenario.opt(ScenarioAccessi.COMUNE_RICHIESTA);
            case INTERNO -> operatore(TipoErogatore.INTERNO_BANCO);
            default -> operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        };

        MockHttpServletResponse esito = esito(account, get(pagina).accept(MediaType.TEXT_HTML));

        assertThat(esito.getStatus()).as(pagina).isEqualTo(403);
        String corpo = esito.getContentAsString();
        assertThat(corpo).as("nessun quadro del Banco").doesNotContain("id=\"monitoraggio-banco\"");
        assertThat(corpo).as("nessun modulo della scheda").doesNotContain("id=\"scheda-trimestrale\"");
    }

    @Test
    @DisplayName("C4 · La pagina operatore ha il modulo OPERATORE con le voci delle figure professionali, quella OPT "
            + "il modulo OPT senza inquadramento né figure; il Banco ha il quadro")
    void moduliDelleDashboard() throws Exception {
        String operatore = paginaOk(operatore(TipoErogatore.INTERNO_BANCO), "/operatore/dashboard");
        String formOperatore = form(operatore);
        assertThat(formOperatore).as("modulo OPERATORE").contains("data-tipo=\"OPERATORE\"");
        for (String campo : List.of("luogoNascita", "dataNascita", "contratto", "livello", "costoOrario")) {
            assertThat(formOperatore).as("campo " + campo + " nel modulo operatore").contains("name=\"" + campo + "\"");
        }
        assertThat(formOperatore).as("le voci delle figure professionali").contains("data-figure", "data-voci",
                "data-aggiungi-figura", "data-ore-totale");
        assertThat(formOperatore).as("la tipologia e le ore uniche non ci sono più")
                .doesNotContain("name=\"tipologia\"", "name=\"ore\"");

        String formOpt = form(paginaOk(scenario.opt(ScenarioAccessi.COMUNE_RICHIESTA), "/opt/dashboard"));
        assertThat(formOpt).as("modulo OPT").contains("data-tipo=\"OPT\"");
        for (String campo : List.of("luogoNascita", "dataNascita", "contratto", "livello", "costoOrario")) {
            assertThat(formOpt)
                    .as("nessun campo " + campo + " nel modulo OPT").doesNotContain("name=\"" + campo + "\"");
        }
        assertThat(formOpt).as("nessuna voce delle figure nel modulo OPT").doesNotContain("data-figure");

        String banco = paginaOk(scenario.banco(), "/banco/dashboard");
        assertThat(banco).as("il Banco ha il quadro del monitoraggio").contains("id=\"monitoraggio-banco\"");
        assertThat(banco).as("il Banco non compila").doesNotContain("id=\"scheda-trimestrale\"");
    }

    // =================================================================================== supporto: account

    /** Operatore nuovo con nome, cognome e codice fiscale sintetici nel profilo (dati preparatori). */
    private Account operatore(TipoErogatore tipo) {
        Account operatore = scenario.operatore(tipo);
        String sigla = sigla(operatore.id());
        jdbc.update("update utenze_profili_operatore set nome = ?, cognome = ?, codice_fiscale = ? where account_id = ?",
                "Nome" + sigla, "Cognome" + sigla, codiceFiscale(), operatore.id());
        return operatore;
    }

    private Account estraneo(Attore attore) {
        return switch (attore) {
            case OPT -> scenario.opt(ScenarioAccessi.COMUNE_RICHIESTA);
            case ALTRO_INTERNO -> operatore(TipoErogatore.INTERNO_BANCO);
            case ALTRO_ESTERNO -> operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        };
    }

    private Map<String, String> anagraficaDelProfilo(Account operatore) {
        return jdbc.queryForObject(
                "select nome, cognome, codice_fiscale from utenze_profili_operatore where account_id = ?",
                (riga, n) -> {
                    Map<String, String> dati = new LinkedHashMap<>();
                    dati.put("nome", riga.getString("nome"));
                    dati.put("cognome", riga.getString("cognome"));
                    dati.put("codiceFiscale", riga.getString("codice_fiscale"));
                    return dati;
                }, operatore.id());
    }

    /** Codice fiscale sintetico di 16 caratteri, unico come richiede il profilo. */
    private static String codiceFiscale() {
        return "TST" + UUID.randomUUID().toString().replace("-", "").substring(0, 13).toUpperCase(Locale.ROOT);
    }

    /** Sei lettere minuscole ricavate da un identificativo, per nomi sintetici distinguibili. */
    private static String sigla(UUID id) {
        StringBuilder lettere = new StringBuilder();
        for (char c : id.toString().replace("-", "").substring(0, 6).toCharArray()) {
            lettere.append((char) ('a' + Character.digit(c, 16)));
        }
        return lettere.toString();
    }

    // =================================================================================== supporto: HTTP

    private MockHttpSession sessione(Account account) throws Exception {
        MockHttpSession sessione = sessioni.get(account.id());
        if (sessione == null) {
            sessione = http.accedi(account);
            sessioni.put(account.id(), sessione);
        }
        return sessione;
    }

    /** Esegue la richiesta con la sessione dell'account e il suo token CSRF. */
    private MockHttpServletResponse esegui(Account account, MockHttpServletRequestBuilder richiesta)
            throws Exception {
        MockHttpSession sessione = sessione(account);
        Csrf csrf = token.computeIfAbsent(sessione, s -> {
            try {
                return http.csrf(s);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        return http.esegui(richiesta.session(sessione).header(csrf.header(), csrf.token()));
    }

    private MockHttpServletResponse esito(Account account, MockHttpServletRequestBuilder richiesta) throws Exception {
        return esegui(account, richiesta);
    }

    private static String modulo(int[] trimestre) {
        return SCHEDE + "/modulo?anno=" + trimestre[0] + "&trimestre=" + trimestre[1];
    }

    private static String invii(int[] trimestre, String tipo, String stato) {
        return TRIMESTRI + "/" + trimestre[0] + "/" + trimestre[1] + "/invii?tipo=" + tipo + "&stato=" + stato
                + "&dimensione=100";
    }

    private MockHttpServletResponse invia(Account account, int[] trimestre, Map<String, Object> corpo)
            throws Exception {
        return nelTrimestre(trimestre, () -> esegui(account,
                post(SCHEDE + "?anno=" + trimestre[0] + "&trimestre=" + trimestre[1])
                        .contentType(MediaType.APPLICATION_JSON).content(json(corpo))));
    }

    /** Il modulo di un trimestre riservato, aperto quando quel trimestre è l'ultimo concluso. */
    private MockHttpServletResponse apriModulo(Account account, int[] trimestre) throws Exception {
        return nelTrimestre(trimestre, () -> esegui(account, get(modulo(trimestre))));
    }

    /**
     * Esegue una richiesta con il calendario del monitoraggio nel trimestre dopo quello indicato, che così è l'ultimo
     * concluso; i trimestri in corso o futuri restano tali con l'orologio di sistema.
     */
    private MockHttpServletResponse nelTrimestre(int[] trimestre, Richiesta richiesta) throws Exception {
        LocalDate oggi = oggiARoma();
        boolean concluso = trimestre[0] < oggi.getYear()
                || trimestre[0] == oggi.getYear() && trimestre[1] < trimestre(oggi);
        if (concluso) {
            calendario.dopo(trimestre[0], trimestre[1]);
        }
        try {
            return richiesta.esegui();
        } finally {
            calendario.ripristina();
        }
    }

    /** Una richiesta HTTP della suite. */
    @FunctionalInterface
    private interface Richiesta {
        MockHttpServletResponse esegui() throws Exception;
    }

    private String inviaOk(Account account, int[] trimestre, Map<String, Object> corpo) throws Exception {
        MockHttpServletResponse esito = invia(account, trimestre, corpo);
        assertThat(esito.getStatus()).as("invio preparatorio: " + esito.getContentAsString()).isEqualTo(201);
        return JsonPath.read(esito.getContentAsString(), "$.id");
    }

    private MockHttpServletResponse rettifica(Account account, String id, int versione, Map<String, Object> corpo)
            throws Exception {
        return esegui(account, put(SCHEDE + "/" + id + "?versione=" + versione)
                .contentType(MediaType.APPLICATION_JSON).content(json(corpo)));
    }

    private String leggiScheda(Account account, String id) throws Exception {
        MockHttpServletResponse esito = esito(account, get(SCHEDE + "/" + id));
        assertThat(esito.getStatus()).as("lettura della scheda").isEqualTo(200);
        return esito.getContentAsString();
    }

    private String riepilogo(int[] trimestre) throws Exception {
        MockHttpServletResponse esito = esito(scenario.banco(), get(TRIMESTRI + "/" + trimestre[0] + "/" + trimestre[1]));
        assertThat(esito.getStatus()).as("quadro del trimestre").isEqualTo(200);
        return esito.getContentAsString();
    }

    private List<Map<String, Object>> righeInviate(int[] trimestre, String tipo, Account account) throws Exception {
        MockHttpServletResponse esito = esito(scenario.banco(), get(invii(trimestre, tipo, "inviate")));
        assertThat(esito.getStatus()).isEqualTo(200);
        List<Map<String, Object>> righe = JsonPath.read(esito.getContentAsString(), "$.elementi");
        return righe.stream().filter(riga -> account.id().toString().equals(riga.get("id"))).toList();
    }

    private long totaleMie(Account account) throws Exception {
        MockHttpServletResponse esito = esito(account, get(SCHEDE + "/mie?dimensione=100"));
        assertThat(esito.getStatus()).isEqualTo(200);
        return numero(esito.getContentAsString(), "$.totale");
    }

    /** Apre o chiude la finestra delle rettifiche degli operatori dalle Impostazioni del Banco. */
    private void impostaFinestra(boolean aperta, String scadenza) throws Exception {
        MockHttpServletResponse attuale = esegui(scenario.banco(), get(FINESTRA));
        assertThat(attuale.getStatus()).isEqualTo(200);
        long revisione = ((Number) JsonPath.read(attuale.getContentAsString(), "$.versioneRecord")).longValue();
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("correzioniAbilitate", aperta);
        corpo.put("scadenzaCorrezioni", scadenza);
        corpo.put("versioneRecord", revisione);
        MockHttpServletResponse esito = esegui(scenario.banco(), put(FINESTRA)
                .contentType(MediaType.APPLICATION_JSON).content(json(corpo)));
        assertThat(esito.getStatus()).as("finestra delle rettifiche: " + esito.getContentAsString()).isEqualTo(200);
    }

    private String paginaOk(Account account, String pagina) throws Exception {
        MockHttpServletResponse esito = esito(account, get(pagina).accept(MediaType.TEXT_HTML));
        assertThat(esito.getStatus()).as(pagina).isEqualTo(200);
        return esito.getContentAsString();
    }

    /** Il modulo della scheda trimestrale della pagina, dall'apertura alla chiusura del form. */
    private static String form(String pagina) {
        int inizio = pagina.indexOf("id=\"scheda-trimestrale\"");
        assertThat(inizio).as("la pagina contiene il modulo della scheda trimestrale").isNotNegative();
        int apertura = pagina.lastIndexOf("<form", inizio);
        int chiusura = pagina.indexOf("</form>", inizio);
        return pagina.substring(apertura, chiusura);
    }

    // =================================================================================== supporto: corpi JSON

    /**
     * Corpo dell'operatore: inquadramento senza livello (Co.Co.Co.), una figura professionale (psicologo, 10 ore) e
     * attività dai 13 numeri.
     */
    private static Map<String, Object> corpo(int[] numeri) {
        Map<String, Object> inquadramento = new LinkedHashMap<>();
        inquadramento.put("luogoNascita", "Napoli");
        inquadramento.put("dataNascita", "1980-01-01");
        inquadramento.put("contratto", "CO_CO_CO");
        inquadramento.put("livello", null);
        inquadramento.put("costoOrario", new BigDecimal("20.00"));
        Map<String, Object> figura = new LinkedHashMap<>();
        figura.put("figura", PSICOLOGO);
        figura.put("ore", new BigDecimal("10"));
        List<Object> figure = new ArrayList<>();
        figure.add(figura);
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("inquadramento", inquadramento);
        corpo.put("figure", figure);
        corpo.put("attivita", attivita(numeri));
        return corpo;
    }

    /** Corpo della OPT: solo l'attività. */
    private static Map<String, Object> corpoOpt(int[] numeri) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("attivita", attivita(numeri));
        return corpo;
    }

    private static Map<String, Object> attivita(int[] numeri) {
        Map<String, Object> radice = new LinkedHashMap<>();
        for (int i = 0; i < CAMPI.size(); i++) {
            imposta(radice, CAMPI.get(i), numeri[i]);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> attivita = (Map<String, Object>) radice.get("attivita");
        return attivita;
    }

    /** Imposta un valore lungo il percorso, come {@code inquadramento.livello} o {@code figure[0].ore}. */
    private static void imposta(Map<String, Object> corpo, String percorso, Object valore) {
        String[] parti = percorso.split("\\.");
        padre(corpo, parti).put(parti[parti.length - 1], valore);
    }

    private static void rimuovi(Map<String, Object> corpo, String percorso) {
        String[] parti = percorso.split("\\.");
        assertThat(padre(corpo, parti).remove(parti[parti.length - 1]))
                .as("campo da omettere presente: " + percorso).isNotNull();
    }

    /** L'oggetto che contiene l'ultimo campo del percorso; un elemento di lista si indica come {@code figure[0]}. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> padre(Map<String, Object> corpo, String[] parti) {
        Map<String, Object> nodo = corpo;
        for (int i = 0; i < parti.length - 1; i++) {
            Matcher elemento = ELEMENTO.matcher(parti[i]);
            if (elemento.matches()) {
                List<Object> lista = (List<Object>) nodo.get(elemento.group(1));
                nodo = (Map<String, Object>) lista.get(Integer.parseInt(elemento.group(2)));
            } else {
                nodo = (Map<String, Object>) nodo.computeIfAbsent(parti[i], k -> new LinkedHashMap<String, Object>());
            }
        }
        return nodo;
    }

    private static String json(Object valore) {
        if (valore == null) {
            return "null";
        }
        if (valore instanceof Map<?, ?> mappa) {
            StringBuilder testo = new StringBuilder("{");
            for (Map.Entry<?, ?> voce : mappa.entrySet()) {
                if (testo.length() > 1) {
                    testo.append(',');
                }
                testo.append(json(String.valueOf(voce.getKey()))).append(':').append(json(voce.getValue()));
            }
            return testo.append('}').toString();
        }
        if (valore instanceof List<?> lista) {
            return "[" + String.join(",", lista.stream().map(SchedaTrimestraleBancoBlackBoxTest::json).toList()) + "]";
        }
        if (valore instanceof BigDecimal decimale) {
            return decimale.toPlainString();
        }
        if (valore instanceof Number || valore instanceof Boolean) {
            return String.valueOf(valore);
        }
        return "\"" + valore.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    // =================================================================================== supporto: verifiche

    private static Map<String, Object> campiErrore(MockHttpServletResponse esito) throws Exception {
        return JsonPath.read(esito.getContentAsString(), "$.campi");
    }

    /** Rifiuto con un solo campo segnalato, quello indicato. */
    private static void assertRifiutoSoloSu(MockHttpServletResponse esito, int stato, String campo) throws Exception {
        assertThat(esito.getStatus()).as(esito.getContentAsString()).isEqualTo(stato);
        assertThat(campiErrore(esito)).as("campo segnalato").containsOnlyKeys(campo);
    }

    /** Nessuna scheda del trimestre per l'account: il modulo non ha una scheda inviata. */
    private void assertNessunaScheda(Account account, int[] trimestre) throws Exception {
        MockHttpServletResponse modulo = apriModulo(account, trimestre);
        assertThat(modulo.getStatus()).isEqualTo(200);
        assertThat(JsonPath.<Object>read(modulo.getContentAsString(), "$.inviata"))
                .as("nessuna scheda registrata").isNull();
    }

    private static void assertAttivita(String scheda, int[] numeri) {
        for (int i = 0; i < CAMPI.size(); i++) {
            Object letto = JsonPath.read(scheda, "$." + CAMPI.get(i));
            assertThat(letto).as(CAMPI.get(i) + " non deve essere vuoto").isNotNull();
            assertThat(((Number) letto).intValue()).as(CAMPI.get(i)).isEqualTo(numeri[i]);
        }
    }

    @SuppressWarnings("unchecked")
    private static void assertSchedaConDati(String scheda, Map<String, Object> corpo) {
        Map<String, Object> inquadramento = (Map<String, Object>) corpo.get("inquadramento");
        for (String campo : List.of("luogoNascita", "dataNascita", "contratto", "livello")) {
            assertThat(JsonPath.<Object>read(scheda, "$.inquadramento." + campo))
                    .as(campo).isEqualTo(inquadramento.get(campo));
        }
        assertDecimale((BigDecimal) inquadramento.get("costoOrario"),
                JsonPath.read(scheda, "$.inquadramento.costoOrario"));
        Map<String, Object> figura = (Map<String, Object>) ((List<Object>) corpo.get("figure")).get(0);
        assertThat(JsonPath.<Object>read(scheda, "$.figure.length()")).as("una figura professionale").isEqualTo(1);
        assertThat(JsonPath.<Object>read(scheda, "$.figure[0].figura")).isEqualTo(figura.get("figura"));
        assertDecimale((BigDecimal) figura.get("ore"), JsonPath.read(scheda, "$.figure[0].ore"));
        assertDecimale((BigDecimal) figura.get("ore"), JsonPath.read(scheda, "$.ore"));
        int[] numeri = new int[CAMPI.size()];
        Map<String, Object> radice = new LinkedHashMap<>();
        radice.put("attivita", corpo.get("attivita"));
        String attese = json(radice);
        for (int i = 0; i < CAMPI.size(); i++) {
            numeri[i] = ((Number) JsonPath.read(attese, "$." + CAMPI.get(i))).intValue();
        }
        assertAttivita(scheda, numeri);
    }

    private static void assertDecimale(BigDecimal atteso, Object letto) {
        assertThat(letto).as("valore decimale atteso " + atteso).isNotNull();
        assertThat(atteso.compareTo(new BigDecimal(String.valueOf(letto))))
                .as("atteso " + atteso + ", letto " + letto).isEqualTo(0);
    }

    private static void assertVociOperatori(String quadro, int[] numeri) {
        for (int i = 0; i < VOCI.size(); i++) {
            assertThat(voce(quadro, "operatori", VOCI.get(i))).as("operatori · " + VOCI.get(i)).isEqualTo(numeri[i]);
        }
    }

    private static long voce(String quadro, String tipo, String voce) {
        return numero(quadro, "$." + tipo + ".voci." + voce);
    }

    private static long numero(String json, String percorso) {
        return ((Number) JsonPath.read(json, percorso)).longValue();
    }

    private static Map<String, Object> figura(String quadro, String nome) {
        List<Map<String, Object>> righe = JsonPath.read(quadro, "$.figure[?(@.nome == '" + nome + "')]");
        assertThat(righe).as("una riga per " + nome).hasSize(1);
        return righe.get(0);
    }

    /** Nome e cognome dell'invio, non quelli nuovi, nel JSON e nell'Excel letti da titolare e Banco. */
    private void assertAnagraficaOriginale(Account operatore, String id, Map<String, String> originale,
            String nuovoNome, String nuovoCognome) throws Exception {
        for (Account lettore : List.of(operatore, scenario.banco())) {
            String scheda = leggiScheda(lettore, id);
            assertThat(JsonPath.<Object>read(scheda, "$.anagrafica.nome")).isEqualTo(originale.get("nome"));
            assertThat(JsonPath.<Object>read(scheda, "$.anagrafica.cognome")).isEqualTo(originale.get("cognome"));
            MockHttpServletResponse excel = esito(lettore, get(SCHEDE + "/" + id + "/excel"));
            assertThat(excel.getStatus()).isEqualTo(200);
            String testo = testoExcel(excel.getContentAsByteArray());
            assertThat(testo).as("l'Excel conserva nome e cognome dell'invio")
                    .contains(originale.get("nome"), originale.get("cognome"));
            assertThat(testo).as("l'Excel non usa il profilo nuovo").doesNotContain(nuovoNome, nuovoCognome);
        }
    }

    /** Testo di tutte le parti XML del file Excel (xlsx è un archivio zip). */
    private static String testoExcel(byte[] xlsx) throws IOException {
        StringBuilder testo = new StringBuilder();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
            ZipEntry voce;
            while ((voce = zip.getNextEntry()) != null) {
                if (voce.getName().endsWith(".xml")) {
                    testo.append(new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        assertThat(testo).as("il file scaricato non è un xlsx leggibile").isNotEmpty();
        return testo.toString();
    }
}
