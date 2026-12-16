package it.unina.picus.agenti.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.monitoraggio.CalendarioMonitoraggioDiProva;
import it.unina.picus.monitoraggio.interno.dominio.FigureDiProva;
import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.DocumentiClientDiProva;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.shared.SessioneDiProva;
import tools.jackson.databind.json.JsonMapper;

/**
 * Gli strumenti di lettura chiamati come li chiama un assistente, per ogni ruolo, su pratiche vere: invio, presa in
 * carico, richieste di disponibilità, assegnazione, proposte, accordo, annullamento, comunicazione e schede del
 * trimestre. Nomi, cognomi, email, telefoni e codice fiscale degli operatori, referente e sede della OPT,
 * descrizioni, luoghi, referenti e preferenze degli appuntamenti, motivi e anagrafica della scheda contengono valori
 * «canarino»: nessuna risposta deve contenerli (QS-15).
 */
@IntegrazionePostgresql
@Tag("task-607")
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@DisplayName("Assistenti AI: strumenti di lettura per ruolo, senza dati personali (QS-15)")
class StrumentiLetturaPostgresTest {

    private static final String DOMINIO = "assistente.example";
    private static final String CLIENT_ID = "https://" + DOMINIO + "/picus/client.json";
    private static final String RITORNO = "https://" + DOMINIO + "/callback";
    private static final String LETTURA = "picus.lettura";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Codice fiscale dell'operatore: valido nella forma, quindi accettato nella scheda. */
    private static final String CODICE_FISCALE = "CNRRSR80A01F839K";
    private static final String TELEFONO_OPERATORE = "+39 333 9876543";
    private static final String TELEFONO_REFERENTE_OPT = "+39 081 5550123";
    private static final String TELEFONO_REFERENTE_ACCORDO = "+39 081 5550999";
    /** Valori che non devono mai uscire: tutti contengono «anar» oppure sono numeri e codici scelti apposta. */
    private static final List<String> CANARINI = List.of("anar", CODICE_FISCALE, "9876543", "5550123", "5550999",
            "riservato.example");

    private static final String DATA_ACCORDO = "2030-03-14T10:30";
    private static final String DATA_PROPOSTA = "2030-03-20T10:00";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private DocumentiClientDiProva documenti;
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();
    private AssistenteDiProva assistente;
    private final List<String> risposte = new ArrayList<>();

    private long misura;
    private UUID banco;
    private UUID opt;
    private UUID operatore;

    private UUID confermata;
    private UUID conProposta;
    private UUID creata;
    private UUID inAttesa;
    private UUID annullata;
    private UUID comunicazione;

    @BeforeEach
    void prepara() throws Exception {
        calendario.dopo(2026, 2);
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();
        risposte.clear();

        misura = dati.misura("M01");
        banco = dati.banco("Banco di prova");
        opt = dati.opt("OPT Aurora", "napoli");
        dati.offerta(opt, misura);
        operatore = dati.operatore("Canarino Riservatissimo", "INTERNO_BANCO", "napoli", false, misura);
        datiPersonali();

        documenti.pubblica(new DocumentoClient(URI.create(CLIENT_ID), "Assistente di prova", List.of(RITORNO)));
        assistente = new AssistenteDiProva(mvc, CLIENT_ID, RITORNO);
        come(banco).post("/api/assistenti/impostazioni/domini", "{\"dominio\": \"" + DOMINIO + "\"}")
                .andExpect(status().isOk());
        for (String ruolo : List.of("BANCO", "OPT", "OPERATORE")) {
            accendi(ruolo);
        }

        confermata = inProgrammazione();
        come(banco).post("/api/richieste/{id}/conferma", json(accordo()), confermata).andExpect(status().isOk());
        conProposta = inProgrammazione();
        come(banco).post("/api/richieste/{id}/proposte", json(proposta()), conProposta).andExpect(status().isOk());
        inAttesa = presaInCarico();
        contatta(inAttesa);
        creata = invia();
        annullata = invia();
        come(banco).post("/api/richieste/{id}/annullamento",
                json(Map.of("motivo", "La signora Canarina ha trovato aiuto altrove")), annullata)
                .andExpect(status().isOk());
        comunicazione = UUID.fromString(JsonPath.read(come(banco).post("/api/comunicazioni", json(Map.of(
                        "titolo", "Riunione Canarino", "contenuto", "Testo Canarino riservato",
                        "destinatariTipo", "GRUPPO_OPT_E_OPERATORI",
                        "gruppo", List.of(opt.toString(), operatore.toString()))))
                .andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8), "$.id"));
        come(operatore).post("/api/monitoraggio/schede?anno=2026&trimestre=2", schedaOperatore())
                .andExpect(status().isCreated());
        come(opt).post("/api/monitoraggio/schede?anno=2026&trimestre=2", schedaOpt())
                .andExpect(status().isCreated());
    }

    @AfterEach
    void ripristina() {
        calendario.ripristina();
    }

    @Test
    @DisplayName("Gli ultimi trenta giorni includono oggi e iniziano alla mezzanotte italiana del ventinovesimo giorno prima")
    void trentaGiorniInclusivi() throws Exception {
        var inizio = java.time.LocalDate.now(OraDiRoma.FUSO).minusDays(29).atStartOfDay(OraDiRoma.FUSO)
                .toOffsetDateTime();
        jdbc.update("update richieste set esito_il = ? where id = ?", inizio, confermata);
        jdbc.update("update richieste set esito_il = ? where id = ?", inizio.minusSeconds(1), annullata);
        String risposta = chiama(collega(banco), "riepilogo_banco", Map.of());
        assertThat(JsonPath.<Integer>read(risposta, "$.result.structuredContent.esiti.confermate")).isOne();
        assertThat(JsonPath.<Integer>read(risposta, "$.result.structuredContent.esiti.annullate")).isZero();
    }

    @Test
    @DisplayName("I contatti si paginano nel modulo richieste anche quando non ci sono più notifiche")
    void pagineContatti() throws Exception {
        for (int i = 0; i < 20; i++) {
            contatta(presaInCarico());
        }
        jdbc.update("delete from comunicazioni_avvisi_operativi");
        String token = collega(operatore);
        for (boolean tutte : List.of(false, true)) {
            String elenco = chiama(token, "richieste_disponibilita", Map.of("tutte", tutte, "pagina", 2));
            assertThat(JsonPath.<Integer>read(elenco, "$.result.structuredContent.totale")).isEqualTo(tutte ? 23 : 21);
            assertThat(JsonPath.<List<?>>read(elenco, "$.result.structuredContent.elementi")).hasSize(tutte ? 3 : 1);
        }
    }

    @Test
    @DisplayName("Il Banco legge coda, dettagli, archivio, comunicazioni e monitoraggio: operatori solo come "
            + "pseudonimo, nessun luogo, referente, descrizione o motivo")
    void banco() throws Exception {
        String token = collega(banco);

        assertThat(nomiStrumenti(token)).containsExactlyInAnyOrder("chi_sono", "notifiche", "catalogo",
                "dettaglio_richiesta", "riepilogo_banco", "coda_richieste", "archivio_esiti",
                "comunicazioni_inviate", "quadro_trimestre", "invii_mancanti", "prendi_in_carico",
                "promemoria_lettura", "dai_assenso", "proponi_appuntamento", "segna_notifiche_lette", "esito_azione");

        String riepilogo = chiama(token, "riepilogo_banco", Map.of());
        assertThat(JsonPath.<Integer>read(riepilogo, "$.result.structuredContent.aperte")).isEqualTo(3);
        String coda = chiama(token, "coda_richieste", Map.of("stato", "creata"));
        assertThat(JsonPath.<List<String>>read(coda, "$.result.structuredContent.richieste.elementi[*].id"))
                .containsExactly(creata.toString());
        assertThat(JsonPath.<String>read(coda, "$.result.structuredContent.richieste.elementi[0].opt"))
                .isEqualTo("OPT Aurora");
        assertThat(JsonPath.<Boolean>read(coda,
                "$.result.structuredContent.richieste.elementi[0].descrizionePresente")).isTrue();

        String dettaglio = chiama(token, "dettaglio_richiesta", Map.of("richiesta", confermata.toString()));
        assertThat(JsonPath.<String>read(dettaglio, "$.result.structuredContent.erogatore"))
                .matches("Operatore [0-9A-F]{6}");
        assertThat(JsonPath.<String>read(dettaglio, "$.result.structuredContent.appuntamento.modalita"))
                .isEqualTo("IN_PRESENZA");
        assertThat(JsonPath.<String>read(dettaglio, "$.result.structuredContent.contatti[0].erogatore"))
                .matches("Operatore [0-9A-F]{6}");
        chiama(token, "dettaglio_richiesta", Map.of("richiesta", conProposta.toString()));
        String attesa = chiama(token, "dettaglio_richiesta", Map.of("richiesta", inAttesa.toString()));
        assertThat(JsonPath.<String>read(attesa, "$.result.structuredContent.contatti[0].esito"))
                .isEqualTo("IN_ATTESA");
        chiama(token, "dettaglio_richiesta", Map.of("richiesta", annullata.toString()));

        String archivio = chiama(token, "archivio_esiti", Map.of());
        assertThat(JsonPath.<List<String>>read(archivio, "$.result.structuredContent..id"))
                .contains(annullata.toString());
        String inviate = chiama(token, "comunicazioni_inviate", Map.of());
        assertThat(JsonPath.<Integer>read(inviate, "$.result.structuredContent.elementi[0].destinatari"))
                .isEqualTo(2);
        assertThat(JsonPath.<Integer>read(inviate, "$.result.structuredContent.elementi[0].daConfermare"))
                .isEqualTo(2);

        String quadro = chiama(token, "quadro_trimestre", Map.of("anno", 2026, "trimestre", 2));
        assertThat(JsonPath.<Object>read(quadro, "$.result.structuredContent.oreECosto"))
                .as("con una sola scheda di operatore ore e costo non si mostrano").isNull();
        assertThat(JsonPath.<Integer>read(quadro, "$.result.structuredContent.operatori.ricevute")).isEqualTo(1);
        chiama(token, "invii_mancanti", Map.of("anno", 2026, "trimestre", 2));
        chiama(token, "notifiche", Map.of());
        chiama(token, "catalogo", Map.of("comune", "nap"));
        chiama(token, "chi_sono", Map.of());

        assertNessunCanarino();
        assertThat(come(banco).get("/api/richieste/{id}", confermata).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(StandardCharsets.UTF_8))
                .as("le pagine di PICUS mostrano i canarini: il controllo sulle risposte non è vuoto")
                .contains("Sala Canarino", "Canarozzi", "Canarinuzzo");
    }

    @Test
    @DisplayName("La OPT legge le sue richieste, calendario, offerta, comunicazioni e scheda; le proposte tra Banco "
            + "ed erogatore non sono sue")
    void opt() throws Exception {
        String token = collega(opt);

        assertThat(nomiStrumenti(token)).containsExactlyInAnyOrder("chi_sono", "notifiche", "catalogo",
                "dettaglio_richiesta", "mie_richieste", "proposte_appuntamento", "calendario",
                "richieste_disponibilita", "comunicazioni_ricevute", "scheda_trimestre", "mia_offerta",
                "rispondi_disponibilita", "conferma_lettura", "dai_assenso", "proponi_appuntamento",
                "segna_notifiche_lette", "esito_azione");

        String mie = chiama(token, "mie_richieste", Map.of());
        assertThat(JsonPath.<Integer>read(mie, "$.result.structuredContent.totale")).isEqualTo(5);
        chiama(token, "dettaglio_richiesta", Map.of("richiesta", confermata.toString()));
        chiama(token, "dettaglio_richiesta", Map.of("richiesta", conProposta.toString()));
        assistente.strumento(token, "proposte_appuntamento", json(Map.of("richiesta", conProposta.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.isError").value(true))
                .andExpect(jsonPath("$.result.content[0].text").value("Questo dato non è consultabile dal tuo "
                        + "account."));
        String agenda = chiama(token, "calendario", Map.of("dal", "2030-03-01", "al", "2030-03-31"));
        assertThat(JsonPath.<List<String>>read(agenda, "$.result.structuredContent.appuntamenti[*].richiesta"))
                .containsExactly(confermata.toString());
        chiama(token, "richieste_disponibilita", Map.of("tutte", true));
        String ricevute = chiama(token, "comunicazioni_ricevute", Map.of());
        assertThat(JsonPath.<Boolean>read(ricevute, "$.result.structuredContent.elementi[0].confermata")).isFalse();
        String letta = chiama(token, "comunicazioni_ricevute", Map.of("comunicazione", comunicazione.toString()));
        assertThat(JsonPath.<String>read(letta, "$.result.structuredContent.pagina"))
                .endsWith("/comunicazioni/" + comunicazione);
        String scheda = chiama(token, "scheda_trimestre", Map.of("anno", 2026, "trimestre", 2));
        assertThat(JsonPath.<Boolean>read(scheda, "$.result.structuredContent.inviata")).isTrue();
        String offerta = chiama(token, "mia_offerta", Map.of());
        assertThat(JsonPath.<String>read(offerta, "$.result.structuredContent.misure[0].erogazione"))
                .isEqualTo("DIRETTA");
        chiama(token, "notifiche", Map.of());
        chiama(token, "chi_sono", Map.of());

        assertThat(jdbc.queryForObject("""
                select count(*) from comunicazioni_destinatari where comunicazione_id = ? and confermata_il is not null
                """, Integer.class, comunicazione)).as("leggere dall'assistente non conferma la ricezione")
                .isZero();
        assertNessunCanarino();
    }

    @Test
    @DisplayName("L'operatore legge le richieste di disponibilità, gli appuntamenti, le proposte e la sua scheda "
            + "senza la propria anagrafica")
    void operatore() throws Exception {
        String token = collega(operatore);

        assertThat(nomiStrumenti(token)).containsExactlyInAnyOrder("chi_sono", "notifiche", "catalogo",
                "dettaglio_richiesta", "proposte_appuntamento", "calendario", "richieste_disponibilita",
                "comunicazioni_ricevute", "scheda_trimestre", "rispondi_disponibilita", "conferma_lettura",
                "dai_assenso", "proponi_appuntamento", "segna_notifiche_lette", "esito_azione");

        String disponibilita = chiama(token, "richieste_disponibilita", Map.of());
        assertThat(JsonPath.<List<String>>read(disponibilita,
                "$.result.structuredContent.elementi[*].richiesta")).containsExactly(inAttesa.toString());
        assertThat(JsonPath.<String>read(disponibilita, "$.result.structuredContent.elementi[0].esito"))
                .isEqualTo("IN_ATTESA");
        String tutte = chiama(token, "richieste_disponibilita", Map.of("tutte", true));
        assertThat(JsonPath.<Integer>read(tutte, "$.result.structuredContent.totale")).isEqualTo(3);
        String agenda = chiama(token, "calendario", Map.of("dal", "2030-03-01", "al", "2030-03-31"));
        assertThat(JsonPath.<String>read(agenda, "$.result.structuredContent.appuntamenti[0].ruolo"))
                .isEqualTo("EROGATORE");
        chiama(token, "dettaglio_richiesta", Map.of("richiesta", confermata.toString()));
        String proposte = chiama(token, "proposte_appuntamento", Map.of("richiesta", conProposta.toString()));
        assertThat(JsonPath.<Boolean>read(proposte, "$.result.structuredContent.proposte.aperta")).isTrue();
        chiama(token, "comunicazioni_ricevute", Map.of("solo_da_confermare", true));
        String scheda = chiama(token, "scheda_trimestre", Map.of());
        assertThat(JsonPath.<Integer>read(scheda, "$.result.structuredContent.attivita['nuclei.incontrati']"))
                .isEqualTo(24);
        chiama(token, "notifiche", Map.of());
        chiama(token, "chi_sono", Map.of());

        assertNessunCanarino();
    }

    @Test
    @DisplayName("I tre elenchi dichiarano e applicano i limiti di ricerca del sito")
    void limitiRicerca() throws Exception {
        String tokenBanco = collega(banco);
        String tokenOpt = collega(opt);
        for (String nome : List.of("coda_richieste", "archivio_esiti", "mie_richieste")) {
            String token = nome.equals("mie_richieste") ? tokenOpt : tokenBanco;
            String strumenti = assistente.strumenti(token).andExpect(status().isOk()).andReturn().getResponse()
                    .getContentAsString(StandardCharsets.UTF_8);
            String limite = "$.result.tools[?(@.name == '" + nome + "')].inputSchema.properties.cerca.maxLength";
            assertThat(JsonPath.<List<Integer>>read(strumenti, limite)).as(nome).containsExactly(100);

            chiama(token, nome, Map.of("cerca", "a b c d e f g h i " + "z".repeat(82)));
            // Il protocollo applica maxLength prima dello strumento e localizza il messaggio autonomamente.
            assistente.strumento(token, nome, json(Map.of("cerca", "x".repeat(101))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.isError").value(true))
                    .andExpect(jsonPath("$.result.content[0].text", containsString("100")));
            ricercaRifiutata(token, nome, "a b c d e f g h i j k", "Cerca al massimo 10 parole");
            ricercaRifiutata(token, nome, "buono\npasto", "Il testo da cercare contiene caratteri non ammessi");
        }
    }

    private void ricercaRifiutata(String token, String nome, String testo, String messaggio) throws Exception {
        assistente.strumento(token, nome, json(Map.of("cerca", testo)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.isError").value(true))
                .andExpect(jsonPath("$.result.content[0].text").value(messaggio));
    }

    @Test
    @DisplayName("Una richiesta di un'altra OPT e una inesistente restituiscono lo stesso errore senza dati")
    void richiestaNonConsultabile() throws Exception {
        UUID altraOpt = dati.opt("OPT Borea", "napoli");
        String token = collega(altraOpt);
        assistente.strumento(token, "chi_sono", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.ruolo").value("OPT"));

        List<Object> risultati = new ArrayList<>();
        for (UUID richiesta : List.of(confermata, UUID.randomUUID())) {
            String corpo = assistente.strumento(token, "dettaglio_richiesta",
                            json(Map.of("richiesta", richiesta.toString())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.isError").value(true))
                    .andExpect(jsonPath("$.result.structuredContent").doesNotExist())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(corpo).doesNotContain("Exception", "OPT Aurora", richiesta.toString());
            risultati.add(JsonPath.read(corpo, "$.result"));
        }
        assertThat(risultati.get(0)).isEqualTo(risultati.get(1));
        assertThat(jdbc.queryForList("""
                select esito from registro_operazioni
                where account_id = ? and operazione = 'ASSISTENTE_STRUMENTO' and risorsa = 'dettaglio_richiesta'
                """, String.class, altraOpt)).hasSize(2).doesNotContain("RIUSCITA");
    }

    @Test
    @Tag("blackbox")
    @DisplayName("#607 · L'elenco delle notifiche non lette dell'assistente non modifica la campanella della OPT")
    void notificheDiSolaLettura() throws Exception {
        String token = collega(opt);
        int prima = nonLetteDellaOpt();
        assertThat(prima).as("la OPT ha notifiche da leggere").isPositive();

        String risposta = chiama(token, "notifiche", Map.of("solo_non_lette", true));

        assertThat(JsonPath.<Integer>read(risposta, "$.result.structuredContent.nonLette"))
                .as("conteggio dell'assistente").isEqualTo(prima);
        assertThat(JsonPath.<List<String>>read(risposta,
                "$.result.structuredContent.notifiche.elementi[*].comunicazione"))
                .as("comunicazione della OPT nella risposta").contains(comunicazione.toString());
        assertThat(nonLetteDellaOpt()).as("conteggio in PICUS dopo la consultazione").isEqualTo(prima);
        assertNessunCanarino();
    }

    private int nonLetteDellaOpt() throws Exception {
        String risposta = come(opt).get("/api/notifiche/non-lette").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(risposta, "$.nonLette");
    }

    @Test
    @DisplayName("#607 · Anche gli errori su richieste e comunicazioni altrui, inesistenti o di un altro ruolo "
            + "non contengono i dati esclusi")
    void erroriSenzaDatiEsclusi() throws Exception {
        UUID altraOpt = dati.opt("OPT Borea", "napoli");
        String perAltraOpt = collega(altraOpt);
        String perOperatore = collega(operatore);
        String perBanco = collega(banco);

        errore(perAltraOpt, "dettaglio_richiesta", Map.of("richiesta", confermata.toString()));
        errore(perAltraOpt, "dettaglio_richiesta", Map.of("richiesta", annullata.toString()));
        errore(perAltraOpt, "proposte_appuntamento", Map.of("richiesta", conProposta.toString()));
        errore(perAltraOpt, "comunicazioni_ricevute", Map.of("comunicazione", comunicazione.toString()));
        errore(perOperatore, "dettaglio_richiesta", Map.of("richiesta", creata.toString()));
        errore(perOperatore, "proposte_appuntamento", Map.of("richiesta", creata.toString()));
        errore(perBanco, "dettaglio_richiesta", Map.of("richiesta", UUID.randomUUID().toString()));
        String strumentoEstraneo = assistente.strumento(perBanco, "scheda_trimestre", "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value("Unknown tool: scheda_trimestre"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        risposte.add(strumentoEstraneo);

        assertNessunCanarino();
        assertThat(risposte).as("nessun dettaglio tecnico o identificativo delle altre parti")
                .allSatisfy(risposta -> assertThat(risposta).doesNotContain("Exception", opt.toString(), operatore.toString()));
        assertThat(jdbc.queryForObject("""
                select count(*) from comunicazioni_destinatari where comunicazione_id = ? and confermata_il is not null
                """, Integer.class, comunicazione)).as("gli errori non toccano i riscontri").isZero();
    }

    /** Chiama lo strumento, si aspetta un rifiuto e conserva la risposta per il controllo dei canarini. */
    private void errore(String token, String nome, Map<String, Object> argomenti) throws Exception {
        String corpo = assistente.strumento(token, nome, json(argomenti))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.isError").value(true))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        risposte.add(corpo);
    }

    // ------------------------------------------------------------------ assistente

    private String collega(UUID account) throws Exception {
        return assistente.collega(come(account), LETTURA).accesso();
    }

    private List<String> nomiStrumenti(String token) throws Exception {
        String corpo = assistente.strumenti(token).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        risposte.add(corpo);
        return JsonPath.read(corpo, "$.result.tools[*].name");
    }

    /** Chiama lo strumento, si aspetta un risultato senza errore e lo conserva per il controllo dei canarini. */
    private String chiama(String token, String nome, Map<String, Object> argomenti) throws Exception {
        String corpo = assistente.strumento(token, nome, json(argomenti))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<List<Boolean>>read(corpo, "$..isError")).as("%s: %s", nome, corpo)
                .doesNotContain(true);
        assertThat(JsonPath.<Object>read(corpo, "$.result.structuredContent")).as("%s: %s", nome, corpo)
                .isNotNull();
        risposte.add(corpo);
        return corpo;
    }

    private void assertNessunCanarino() {
        assertThat(risposte).isNotEmpty();
        for (String risposta : risposte) {
            String minuscola = risposta.toLowerCase(Locale.ROOT);
            for (String canarino : CANARINI) {
                assertThat(minuscola).as("risposta con «%s»: %s", canarino, risposta)
                        .doesNotContain(canarino.toLowerCase(Locale.ROOT));
            }
        }
    }

    // ------------------------------------------------------------------ pratiche

    private UUID invia() throws Exception {
        String corpo = json(Map.of("misuraId", misura, "tipoDestinatario", "PERSONA", "comuneCodice", "napoli",
                "description", "Il signor Gennaro Canarinuzzo, via dei Canarini 3, chiede aiuto per la spesa"));
        return UUID.fromString(JsonPath.read(come(opt).post("/api/richieste", corpo)
                .andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8), "$.id"));
    }

    private UUID presaInCarico() throws Exception {
        UUID richiesta = invia();
        come(banco).post("/api/richieste/{id}/presa-in-carico", null, richiesta).andExpect(status().isOk());
        return richiesta;
    }

    private UUID contatta(UUID richiesta) throws Exception {
        return UUID.fromString(JsonPath.read(come(banco).post("/api/richieste/{id}/contatti",
                        json(Map.of("erogatoreId", operatore.toString(), "ambito", "STESSO_COMUNE")), richiesta)
                .andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8), "$.id"));
    }

    private UUID inProgrammazione() throws Exception {
        UUID richiesta = presaInCarico();
        UUID contatto = contatta(richiesta);
        come(operatore).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": true}", contatto)
                .andExpect(status().isOk());
        come(banco).post("/api/contatti-disponibilita/{id}/assegnazione", null, contatto)
                .andExpect(status().isOk());
        return richiesta;
    }

    private static Map<String, Object> accordo() {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("modalita", "IN_PRESENZA");
        corpo.put("dataOra", DATA_ACCORDO);
        corpo.put("luogo", "Sala Canarino, piazza Riservata 5");
        corpo.put("nomeReferente", "Ermenegildo");
        corpo.put("cognomeReferente", "Canarozzi");
        corpo.put("telefonoReferente", TELEFONO_REFERENTE_ACCORDO);
        return corpo;
    }

    private static Map<String, Object> proposta() {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("modalita", "IN_PRESENZA");
        corpo.put("dataOra", DATA_PROPOSTA);
        corpo.put("luogo", "Ufficio Canarello, vicolo Nascosto 2");
        corpo.put("preferenze", "Solo di mattina, chiedere del signor Canarone");
        return corpo;
    }

    private static String schedaOperatore() {
        return """
                {"inquadramento":{"luogoNascita":"Borgo Canarino","dataNascita":"1980-01-01",
                "contratto":"PART_TIME_INDETERMINATO","livello":"D1","costoOrario":18.4},
                "figure":[{"figura":"%s","ore":126.5}],
                "attivita":{"nuclei":{"incontrati":24,"serviziPubblici":9,"serviziPrivati":3},
                "destinatari":{"donne":31,"uomini":27},"eta":{"minori":12,"da18a29":9,"da30a64":29,"da65":8},
                "diCui":{"disabilita":4,"paesiTerzi":6,"stranieriMinoranze":9,"senzaDimora":2}}}"""
                .formatted(FigureDiProva.ASSISTENTE_SOCIALE);
    }

    private static String schedaOpt() {
        return """
                {"attivita":{"nuclei":{"incontrati":10,"serviziPubblici":2,"serviziPrivati":1},
                "destinatari":{"donne":5,"uomini":4},"eta":{"minori":2,"da18a29":3,"da30a64":4,"da65":0},
                "diCui":{"disabilita":1,"paesiTerzi":1,"stranieriMinoranze":1,"senzaDimora":1}}}""";
    }

    // ------------------------------------------------------------------ dati

    /** Anagrafiche con i canarini, dove PICUS le tiene. */
    private void datiPersonali() {
        jdbc.update("update utenze_account set email = ? where id = ?", "canarino.banco@riservato.example", banco);
        jdbc.update("update utenze_account set email = ? where id = ?", "canarino.opt@riservato.example", opt);
        jdbc.update("update utenze_account set email = ? where id = ?", "canarino.operatore@riservato.example",
                operatore);
        jdbc.update("""
                update utenze_profili_operatore set nome = 'Canarino', cognome = 'Riservatissimo',
                       codice_fiscale = ?, telefono = ? where account_id = ?
                """, CODICE_FISCALE, TELEFONO_OPERATORE, operatore);
        jdbc.update("""
                update utenze_profili_opt set referente_nome = 'Ottavio', referente_cognome = 'Canarinetti',
                       referente_telefono = ?, sede_indirizzo = 'Via dei Canarini 77, Napoli',
                       sede_latitudine = 40.85, sede_longitudine = 14.25 where account_id = ?
                """, TELEFONO_REFERENTE_OPT, opt);
    }

    private void accendi(String ruolo) throws Exception {
        String letto = come(banco).get("/api/assistenti/impostazioni/ruoli/{r}", ruolo)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        int versione = JsonPath.read(letto, "$.versioneRecord");
        come(banco).put("/api/assistenti/impostazioni/ruoli/{r}",
                        "{\"attivi\": true, \"versioneRecord\": " + versione + "}", ruolo)
                .andExpect(status().isOk());
    }

    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }

    private static String json(Object corpo) {
        return JSON.writeValueAsString(corpo);
    }
}
