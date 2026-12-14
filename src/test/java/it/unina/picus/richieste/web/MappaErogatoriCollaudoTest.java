package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.assertj.core.groups.Tuple;
import org.attoparser.dom.Element;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.DocumentoHtml;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Collaudo di accettazione della technical task #277 (user story #253) sul codice integrato dalla PR #250: mappa,
 * elenco e stati degli erogatori compatibili nel dettaglio della pratica del Banco.
 *
 * Si lavora via HTTP, con la catena di sicurezza attiva e PostgreSQL 17 in Docker, e ogni risposta si confronta con i
 * dati salvati. Il server fornisce alla mappa e all'elenco gli stessi dati: candidati, contatti, comandi ammessi, sedi
 * delle OPT e attributi della sezione nel dettaglio. Come la mappa li disegna lo collauda
 * src/test/js/mappa-erogatori-collaudo.test.mjs; le regole di dominio sono in MappaErogatoriRegoleTest.
 *
 * Un blocco per ciascun punto della checklist della #277. Completa CatalogoCampaniaEMappaIntegrazioneTest
 * (integrazione dei developer) e CatalogoCampanoCollaudoTest (#275, regola territoriale): qui non si ripetono le isole
 * e i contatti in un solo punto, ma si guarda a ciò che la mappa mostra e alle azioni che ne seguono. Tutti i dati
 * sono sintetici.
 */
@IntegrazionePostgresql
@Tag("task-277")
@DisplayName("Collaudo di mappa, elenco e stati degli erogatori compatibili (#277, US #253)")
class MappaErogatoriCollaudoTest {

    // Codici ISTAT 2026 (V27). Caserta confina con Casagiove, San Nicola la Strada e Maddaloni; con Recale si tocca
    // in un solo punto; Salerno è lontana.
    private static final String CASERTA = "061022";
    private static final String CASAGIOVE = "061018";
    private static final String SAN_NICOLA = "061078";
    private static final String MADDALONI = "061048";
    private static final String RECALE = "061067";
    private static final String SALERNO = "065116";
    private static final String PROCIDA = "063061";
    // Napoli e i suoi 14 comuni confinanti, con il codice di catalogo per quelli storici.
    private static final List<String> VICINI_DI_NAPOLI = List.of("063005", "063020", "063021", "063023", "063026",
        "063041", "063045", "063048", "063063", "063067", "063070", "063089", "portici", "pozzuoli");

    private static final String BLOCCO_DISTANZA = "Si sblocca dopo aver sentito gli erogatori locali.";
    private static final String SOLA_LETTURA = "Potrai chiedere la disponibilità dopo la presa in carico.";
    private static final Instant INVIO = Instant.parse("2026-12-01T09:00:00Z");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private UUID banco;
    private UUID titolare;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        banco = dati.banco("Banco Coordinamento");
        titolare = dati.opt("OPT Richiedente", "napoli");
        dati.offerta(titolare, m01);
    }

    @Nested
    @DisplayName("Punto 1: pratica con candidati in più comuni")
    class CandidatiInPiuComuni {

        private UUID internoCaserta;
        private UUID optCaserta;
        private UUID optCasagiove;
        private UUID esternoSanNicola;
        private UUID centro;
        private UUID richiesta;

        @BeforeEach
        void preparaCandidati() {
            dati.abilitaADistanza(m01);
            internoCaserta = dati.operatore("Operatore interno Caserta", "INTERNO_BANCO", CASERTA, false, m01);
            optCaserta = optConOfferta("OPT Caserta Centro", CASERTA);
            optCasagiove = optConOfferta("OPT Casagiove", CASAGIOVE);
            esternoSanNicola = dati.operatore("Operatore esterno San Nicola", "ESTERNO_PAGATO_BANCO", SAN_NICOLA, false,
                m01);
            dati.comuniDiLavoro(esternoSanNicola, MADDALONI);
            centro = dati.operatore("Centro PICUS", "INTERNO_BANCO", "napoli", true, m01);
            // Esclusi: contatto in un solo punto, comune lontano, misura non offerta.
            optConOfferta("OPT Recale", RECALE);
            dati.operatore("Operatore Salerno", "INTERNO_BANCO", SALERNO, false, m01);
            dati.opt("OPT Caserta senza offerta", CASERTA);
            richiesta = dati.richiesta(titolare, m01, CASERTA, "PRESA_IN_CARICO", INVIO);
        }

        @Test
        @DisplayName("I candidati sono esattamente quelli dei comuni della mappa, con il loro comune e ambito")
        void candidatiConComuneEAmbito() throws Exception {
            List<Map<String, Object>> candidati = candidati(richiesta);

            assertThat(candidati).extracting(c -> id(c, "accountId"), c -> testo(c, "ambito"),
                    c -> testo(c, "comuneCodice"), c -> erogatore(c).get("altriComuni"))
                .containsExactly(
                    tuple(internoCaserta, "STESSO_COMUNE", CASERTA, List.of()),
                    tuple(optCaserta, "STESSO_COMUNE", CASERTA, List.of()),
                    tuple(esternoSanNicola, "COMUNE_LIMITROFO", SAN_NICOLA, List.of(MADDALONI)),
                    tuple(optCasagiove, "COMUNE_LIMITROFO", CASAGIOVE, List.of()),
                    tuple(centro, "CENTRO_PICUS_A_DISTANZA", "napoli", List.of()));
            assertThat(candidati).extracting(c -> testo(c, "tipo")).containsExactly(
                "INTERNO_BANCO", "OPT", "ESTERNO_PAGATO_BANCO", "OPT", "INTERNO_BANCO");
            assertThat(candidati).extracting(c -> testo(c, "nomeVisualizzato")).doesNotContain(
                "OPT Recale", "Operatore Salerno", "OPT Caserta senza offerta", "OPT Richiedente");
        }

        @Test
        @DisplayName("La sezione della mappa riceve il comune della richiesta, la legenda e l'elenco dei comuni")
        void sezioneDellaMappa() throws Exception {
            DocumentoHtml pagina = paginaDelBanco(richiesta);

            assertThat(sezioneMappa(pagina)).hasValueSatisfying(sezione -> assertThat(sezione.getAttributeMap())
                .containsEntry("data-sola-lettura", "false")
                .containsEntry("data-comune-codice", CASERTA)
                .containsEntry("data-comune-istat", CASERTA)
                .containsEntry("data-comune-nome", "Caserta")
                .containsEntry("data-comune-territorio", "Provincia di Caserta (CE)"));
            assertThat(elemento(pagina, "ul", "mappa-legenda").getAttributeValue("aria-label"))
                .isEqualTo("Legenda della mappa");
            assertThat(elemento(pagina, "div", "elenco-territoriale-comuni").getAttributeValue("aria-label"))
                .isEqualTo("Filtra per comune");
            assertThat(elemento(pagina, "div", "mappa-controlli").getAttributeValue("role")).isEqualTo("toolbar");
            assertThat(pagina.id()).contains("candidati");
            assertThat(azioniDellaPagina(pagina)).contains("INTERPELLA");
            assertThat(DocumentoHtml.testo(contenuto(pagina))).doesNotContain(SOLA_LETTURA);
        }

        @Test
        @DisplayName("Le sedi delle OPT candidate si leggono in una volta: indicate, oppure vuote per il municipio")
        void sediDelleOptCandidate() throws Exception {
            impostaSede(optCaserta, "Via Roma 1", 41.0745, 14.3324);

            List<Map<String, Object>> sedi = sedi(List.of(optCaserta, optCasagiove, internoCaserta, centro));

            assertThat(sedi).extracting(s -> uuid(s, "accountId"), s -> s.get("indirizzo"), s -> s.get("latitudine"),
                    s -> s.get("longitudine"))
                .containsExactlyInAnyOrder(
                    tuple(optCaserta, "Via Roma 1", 41.0745, 14.3324),
                    tuple(optCasagiove, null, null, null));
        }

        @Test
        @DisplayName("Ogni erogatore compare una volta per opzione; il Centro anche locale compare in entrambe")
        void unaVoltaPerOpzione() throws Exception {
            UUID centroCaserta = dati.operatore("Centro PICUS Caserta", "INTERNO_BANCO", CASERTA, true, m01);
            dati.comuniDiLavoro(centroCaserta, CASAGIOVE);

            List<Map<String, Object>> candidati = candidati(richiesta);

            List<String> opzioni = candidati.stream().map(c -> id(c, "accountId") + "|" + testo(c, "ambito")).toList();
            assertThat(opzioni).doesNotHaveDuplicates();
            assertThat(candidati).filteredOn(c -> id(c, "accountId").equals(centroCaserta))
                .extracting(c -> testo(c, "ambito"), c -> testo(c, "comuneCodice"),
                    c -> erogatore(c).get("altriComuni"))
                .containsExactly(tuple("STESSO_COMUNE", CASERTA, List.of(CASAGIOVE)),
                    tuple("CENTRO_PICUS_A_DISTANZA", CASERTA, List.of()));
        }
    }

    @Nested
    @DisplayName("Punto 2: candidato compatibile, contatto in attesa e disponibilità confermata")
    class StatiEAzioni {

        private UUID operatore;
        private UUID opt;
        private UUID centro;
        private UUID richiesta;

        @BeforeEach
        void preparaCandidati() {
            dati.abilitaADistanza(m01);
            operatore = dati.operatore("Operatore Caserta", "INTERNO_BANCO", CASERTA, false, m01);
            opt = optConOfferta("OPT Casagiove", CASAGIOVE);
            centro = dati.operatore("Centro PICUS", "INTERNO_BANCO", "napoli", true, m01);
            richiesta = dati.richiesta(titolare, m01, CASERTA, "PRESA_IN_CARICO", INVIO);
        }

        @Test
        @DisplayName("Compatibile mai contattato: nessun contatto, interpello ammesso, distanza bloccata con il motivo")
        void compatibile() throws Exception {
            assertThat(JsonPath.<List<?>>read(corpo(get("/api/richieste/{id}/contatti", richiesta).with(comeBanco())),
                "$")).isEmpty();
            // I comandi dipendono dallo stato della pratica; quale proporre su ogni riga lo decide il browser
            // dall'ultimo contatto dell'opzione, e il server lo ricontrolla a ogni comando.
            assertThat(azioni(richiesta)).contains("INTERPELLA");
            assertThat(bloccoDistanza(richiesta)).isEqualTo(BLOCCO_DISTANZA);

            interpella(richiesta, operatore, "STESSO_COMUNE").andExpect(status().isCreated())
                .andExpect(jsonPath("$.esito").value("IN_ATTESA"))
                .andExpect(jsonPath("$.erogatoreId").value(operatore.toString()))
                .andExpect(jsonPath("$.ambito").value("STESSO_COMUNE"));
            assertThat(dati.contattiInAttesa(richiesta)).isEqualTo(1);
        }

        @Test
        @DisplayName("Contatto in attesa: lo si può ritirare, ma nessun altro si interpella né si assegna")
        void inAttesa() throws Exception {
            UUID contatto = idContatto(interpella(richiesta, operatore, "STESSO_COMUNE"));

            assertThat(azioni(richiesta)).contains("RITIRA_CONTATTO");
            assertThat(ultimoEsito(richiesta, operatore)).isEqualTo("IN_ATTESA");
            interpella(richiesta, opt, "COMUNE_LIMITROFO").andExpect(status().isConflict());
            interpella(richiesta, operatore, "STESSO_COMUNE").andExpect(status().isConflict());
            assegna(contatto).andExpect(status().isConflict());
            assertThat(dati.contatti(richiesta)).isEqualTo(1);
            assertThat(dati.stato(richiesta)).isEqualTo("PRESA_IN_CARICO");
        }

        @Test
        @DisplayName("Disponibilità confermata: l'assegnazione chiude la ricerca e la mappa sparisce dal dettaglio")
        void disponibilitaConfermata() throws Exception {
            UUID contatto = idContatto(interpella(richiesta, opt, "COMUNE_LIMITROFO"));
            rispondi(contatto, opt, true);

            assertThat(ultimoEsito(richiesta, opt)).isEqualTo("DISPONIBILE");
            assertThat(azioni(richiesta)).contains("ASSEGNA");
            assegna(contatto).andExpect(status().isOk());

            assertThat(dati.stato(richiesta)).isEqualTo("IN_PROGRAMMAZIONE");
            assertThat(dati.erogatoreAssegnato(richiesta)).isEqualTo(opt);
            assertThat(dati.ambitoAssegnato(richiesta)).isEqualTo("COMUNE_LIMITROFO");
            mvc.perform(get("/api/richieste/{id}/candidati", richiesta).with(comeBanco()))
                .andExpect(status().isConflict());
            assertThat(sezioneMappa(paginaDelBanco(richiesta))).isEmpty();
        }

        @Test
        @DisplayName("Diniego: non si assegna, si può chiedere di nuovo e si sente il candidato successivo")
        void diniego() throws Exception {
            UUID contatto = idContatto(interpella(richiesta, operatore, "STESSO_COMUNE"));
            rispondi(contatto, operatore, false);

            assertThat(ultimoEsito(richiesta, operatore)).isEqualTo("NON_DISPONIBILE");
            assegna(contatto).andExpect(status().isConflict());
            interpella(richiesta, opt, "COMUNE_LIMITROFO").andExpect(status().isCreated());
            rispondi(idContattoInAttesa(richiesta), opt, false);
            interpella(richiesta, operatore, "STESSO_COMUNE").andExpect(status().isCreated());
            assertThat(ultimoEsito(richiesta, operatore)).as("vale l'ultimo contatto dell'opzione")
                .isEqualTo("IN_ATTESA");
            assertThat(dati.stato(richiesta)).isEqualTo("PRESA_IN_CARICO");
        }

        @Test
        @DisplayName("Contatto ritirato: l'erogatore esce dai candidati e non si interpella più")
        void ritirato() throws Exception {
            UUID contatto = idContatto(interpella(richiesta, opt, "COMUNE_LIMITROFO"));

            mvc.perform(post("/api/richieste/{id}/contatti/{c}/ritiro", richiesta, contatto)
                    .with(comeBanco()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.esito").value("RITIRATO"));

            assertThat(candidati(richiesta)).extracting(c -> id(c, "accountId")).containsExactly(operatore, centro);
            interpella(richiesta, opt, "COMUNE_LIMITROFO").andExpect(status().isConflict());
            assertThat(dati.esitoContatto(contatto)).isEqualTo("RITIRATO");
        }
    }

    @Nested
    @DisplayName("Punto 3: senza candidati locali, con e senza opzione a distanza, e ruolo previsto")
    class SenzaLocaliEAccesso {

        @Test
        @DisplayName("Solo il Centro PICUS a distanza: è l'unico candidato e si interpella subito")
        void soloDistanza() throws Exception {
            dati.abilitaADistanza(m01);
            UUID centro = dati.operatore("Centro PICUS", "INTERNO_BANCO", "napoli", true, m01);
            UUID richiesta = dati.richiesta(titolare, m01, PROCIDA, "PRESA_IN_CARICO", INVIO);

            assertThat(candidati(richiesta)).extracting(c -> id(c, "accountId"), c -> testo(c, "ambito"))
                .containsExactly(tuple(centro, "CENTRO_PICUS_A_DISTANZA"));
            assertThat(bloccoDistanza(richiesta)).isNull();
            assertThat(sezioneMappa(paginaDelBanco(richiesta))).hasValueSatisfying(sezione -> assertThat(
                sezione.getAttributeMap()).containsEntry("data-comune-istat", PROCIDA)
                .containsEntry("data-comune-nome", "Procida"));
            interpella(richiesta, centro, "CENTRO_PICUS_A_DISTANZA").andExpect(status().isCreated());
        }

        @Test
        @DisplayName("Nessun candidato, nemmeno a distanza: elenco vuoto, nessun interpello possibile, rifiuto ammesso")
        void nessunCandidato() throws Exception {
            dati.operatore("Centro PICUS", "INTERNO_BANCO", "napoli", true, m01);
            UUID richiesta = dati.richiesta(titolare, m01, PROCIDA, "PRESA_IN_CARICO", INVIO);

            assertThat(candidati(richiesta)).isEmpty();
            assertThat(motivoBloccoRifiuto(richiesta)).isNull();
            mvc.perform(post("/api/richieste/{id}/rifiuta", richiesta)
                    .with(comeBanco()).with(csrf()))
                .andExpect(status().isOk());
            assertThat(dati.stato(richiesta)).isEqualTo("RIFIUTATA");
        }

        @Test
        @DisplayName("Con locali da sentire il Centro a distanza è bloccato; dopo i loro dinieghi si interpella")
        void distanzaDopoILocali() throws Exception {
            dati.abilitaADistanza(m01);
            UUID locale = dati.operatore("Operatore Caserta", "INTERNO_BANCO", CASERTA, false, m01);
            UUID vicina = optConOfferta("OPT Casagiove", CASAGIOVE);
            UUID centro = dati.operatore("Centro PICUS", "INTERNO_BANCO", "napoli", true, m01);
            UUID richiesta = dati.richiesta(titolare, m01, CASERTA, "PRESA_IN_CARICO", INVIO);

            interpella(richiesta, centro, "CENTRO_PICUS_A_DISTANZA").andExpect(status().isConflict());
            rispondi(idContatto(interpella(richiesta, locale, "STESSO_COMUNE")), locale, false);
            assertThat(bloccoDistanza(richiesta)).as("resta un locale da sentire").isEqualTo(BLOCCO_DISTANZA);
            interpella(richiesta, centro, "CENTRO_PICUS_A_DISTANZA").andExpect(status().isConflict());
            rispondi(idContatto(interpella(richiesta, vicina, "COMUNE_LIMITROFO")), vicina, false);

            assertThat(bloccoDistanza(richiesta)).isNull();
            interpella(richiesta, centro, "CENTRO_PICUS_A_DISTANZA").andExpect(status().isCreated());
        }

        @Test
        @DisplayName("In Creata il Banco vede mappa ed elenco in sola lettura, senza poter interpellare")
        void creataInSolaLettura() throws Exception {
            UUID locale = dati.operatore("Operatore Caserta", "INTERNO_BANCO", CASERTA, false, m01);
            UUID richiesta = dati.richiesta(titolare, m01, CASERTA, "CREATA", INVIO);

            DocumentoHtml pagina = paginaDelBanco(richiesta);
            assertThat(sezioneMappa(pagina)).hasValueSatisfying(sezione -> assertThat(
                sezione.getAttributeValue("data-sola-lettura")).isEqualTo("true"));
            assertThat(DocumentoHtml.testo(contenuto(pagina))).contains(SOLA_LETTURA);
            assertThat(azioniDellaPagina(pagina)).contains("PRENDI_IN_CARICO").doesNotContain("INTERPELLA");
            assertThat(candidati(richiesta)).extracting(c -> id(c, "accountId")).containsExactly(locale);
            interpella(richiesta, locale, "STESSO_COMUNE").andExpect(status().isConflict());
            assertThat(dati.contatti(richiesta)).isZero();
        }

        @Test
        @DisplayName("Candidati, contatti, sedi e interpelli sono negati con 403 alle OPT e agli operatori")
        void negatiAgliAltriRuoli() throws Exception {
            UUID locale = dati.operatore("Operatore Caserta", "INTERNO_BANCO", CASERTA, false, m01);
            UUID optCandidata = optConOfferta("OPT Casagiove", CASAGIOVE);
            UUID optEstranea = dati.opt("OPT estranea", SALERNO);
            UUID richiesta = dati.richiesta(titolare, m01, CASERTA, "PRESA_IN_CARICO", INVIO);
            Map<UUID, String> altri = Map.of(titolare, "OPT", optEstranea, "OPT", optCandidata, "OPT",
                locale, "OPERATORE");

            for (var account : altri.entrySet()) {
                var chi = user(account.getKey().toString()).roles(account.getValue());
                for (var lettura : List.of(get("/api/richieste/{id}/candidati", richiesta),
                    get("/api/richieste/{id}/contatti", richiesta), posizioni(List.of(optCandidata)))) {
                    mvc.perform(lettura.with(chi)).andExpect(status().isForbidden());
                }
                mvc.perform(post("/api/richieste/{id}/contatti", richiesta).with(chi).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(corpoInterpello(locale, "STESSO_COMUNE")))
                    .andExpect(status().isForbidden());
            }
            assertThat(dati.contatti(richiesta)).isZero();
        }

        @Test
        @DisplayName("Candidati, contatti, comandi e sedi chiedono l'accesso: anonimi 401")
        void negatiAgliAnonimi() throws Exception {
            UUID optCandidata = optConOfferta("OPT Casagiove", CASAGIOVE);
            UUID richiesta = dati.richiesta(titolare, m01, CASERTA, "PRESA_IN_CARICO", INVIO);

            for (var lettura : List.of(get("/api/richieste/{id}/candidati", richiesta),
                get("/api/richieste/{id}/contatti", richiesta), get("/api/richieste/{id}/azioni", richiesta),
                posizioni(List.of(optCandidata)))) {
                mvc.perform(lettura).andExpect(status().isUnauthorized());
            }
        }

        @Test
        @DisplayName("Nel dettaglio della OPT titolare non ci sono né la mappa né i candidati")
        void dettaglioDellaTitolareSenzaMappa() throws Exception {
            dati.operatore("Operatore Caserta", "INTERNO_BANCO", CASERTA, false, m01);
            UUID richiesta = dati.richiesta(titolare, m01, CASERTA, "PRESA_IN_CARICO", INVIO);

            String pagina = corpo(get("/richieste/{id}", richiesta).with(user(titolare.toString()).roles("OPT")));

            assertThat(pagina).doesNotContain("id=\"sezione-mappa-erogatori\"", "Operatore Caserta");
        }

        @Test
        @DisplayName("I comandi della pratica: la titolare li legge senza quelli del Banco, gli estranei ricevono 403")
        void comandiDellaPratica() throws Exception {
            dati.abilitaADistanza(m01);
            UUID locale = dati.operatore("Operatore Caserta", "INTERNO_BANCO", CASERTA, false, m01);
            UUID optCandidata = optConOfferta("OPT Casagiove", CASAGIOVE);
            UUID optEstranea = dati.opt("OPT estranea", SALERNO);
            dati.operatore("Centro PICUS", "INTERNO_BANCO", "napoli", true, m01);
            UUID richiesta = dati.richiesta(titolare, m01, CASERTA, "PRESA_IN_CARICO", INVIO);

            // GET /azioni non è tra le regole HTTP del Banco: la consultazione la decide il servizio, che la
            // concede al Banco, alla OPT titolare e all'erogatore assegnato.
            String json = corpo(get("/api/richieste/{id}/azioni", richiesta)
                .with(user(titolare.toString()).roles("OPT")));
            List<String> azioniTitolare = JsonPath.read(json, "$.azioni[*].azione");
            assertThat(azioniTitolare).doesNotContain("INTERPELLA", "RITIRA_CONTATTO", "ASSEGNA", "RIFIUTA");
            assertThat((Object) JsonPath.read(json, "$.bloccoInterpelloADistanza")).isNull();
            assertThat(bloccoDistanza(richiesta)).as("il Banco invece vede il blocco").isEqualTo(BLOCCO_DISTANZA);

            for (UUID opt : List.of(optEstranea, optCandidata)) {
                mvc.perform(get("/api/richieste/{id}/azioni", richiesta).with(user(opt.toString()).roles("OPT")))
                    .andExpect(status().isForbidden());
            }
            mvc.perform(get("/api/richieste/{id}/azioni", richiesta).with(user(locale.toString()).roles("OPERATORE")))
                .andExpect(status().isForbidden());
        }
    }

    @Nested
    @DisplayName("Punto 4: molti candidati e sedi")
    class MoltiCandidati {

        private final List<UUID> opt = new ArrayList<>();
        private final List<UUID> esclusi = new ArrayList<>();
        private UUID richiesta;

        @BeforeEach
        void preparaCandidati() {
            List<String> comuni = new ArrayList<>(List.of("napoli"));
            comuni.addAll(VICINI_DI_NAPOLI);
            for (int i = 0; i < 90; i++) {
                UUID id = optConOfferta("OPT %03d".formatted(i), comuni.get(i % comuni.size()));
                if (conSede(i)) {
                    impostaSede(id, indirizzoDiProva(i), latitudineDiProva(i), longitudineDiProva(i));
                }
                opt.add(id);
            }
            for (int i = 0; i < 6; i++) {
                UUID esterno = dati.operatore("Esterno " + i, "ESTERNO_PAGATO_BANCO", VICINI_DI_NAPOLI.get(i), false,
                    m01);
                dati.comuniDiLavoro(esterno, VICINI_DI_NAPOLI.get(i + 6));
            }
            for (int i = 0; i < 4; i++) {
                dati.operatore("Interno " + i, "INTERNO_BANCO", "napoli", false, m01);
            }
            for (int i = 0; i < 10; i++) {
                esclusi.add(optConOfferta("OPT lontana " + i, i % 2 == 0 ? SALERNO : CASERTA));
            }
            richiesta = dati.richiesta(titolare, m01, "napoli", "PRESA_IN_CARICO", INVIO);
        }

        @Test
        @DisplayName("Tutti i 100 candidati compaiono una volta, nei comuni della mappa e nell'ordine dell'elenco")
        void tuttiICandidati() throws Exception {
            List<Map<String, Object>> candidati = candidati(richiesta);

            assertThat(candidati).hasSize(100);
            assertThat(candidati).extracting(c -> id(c, "accountId")).doesNotHaveDuplicates()
                .containsAll(opt).doesNotContainAnyElementsOf(esclusi).doesNotContain(titolare);
            assertThat(candidati).allSatisfy(c -> assertThat(testo(c, "ambito")).as(testo(c, "nomeVisualizzato"))
                .isEqualTo("napoli".equals(testo(c, "comuneCodice")) ? "STESSO_COMUNE" : "COMUNE_LIMITROFO"));
            List<String> comuniDellaMappa = new ArrayList<>(VICINI_DI_NAPOLI);
            comuniDellaMappa.add("napoli");
            assertThat(candidati).extracting(c -> testo(c, "comuneCodice")).as("tutti e soli i 15 comuni della mappa")
                .containsOnlyElementsOf(comuniDellaMappa).containsAll(comuniDellaMappa);
            List<String> ambiti = candidati.stream().map(c -> testo(c, "ambito")).toList();
            assertThat(ambiti.lastIndexOf("STESSO_COMUNE")).as("prima lo stesso comune, poi i limitrofi")
                .isLessThan(ambiti.indexOf("COMUNE_LIMITROFO"));
        }

        @Test
        @DisplayName("Le sedi di 40 OPT si leggono in una richiesta: coordinate salvate o vuote, solo OPT attive")
        void sediABlocchi() throws Exception {
            int revocata = 3;
            dati.impostaStatoAccount(opt.get(revocata), "REVOCATO");

            List<Map<String, Object>> sedi = sedi(opt.subList(0, 40));

            var attese = new ArrayList<Tuple>();
            for (int i = 0; i < 40; i++) {
                if (i != revocata) {
                    attese.add(conSede(i)
                        ? tuple(opt.get(i), latitudineDiProva(i), longitudineDiProva(i), indirizzoDiProva(i))
                        : tuple(opt.get(i), null, null, null));
                }
            }
            assertThat(sedi).extracting(s -> uuid(s, "accountId"), s -> s.get("latitudine"),
                    s -> s.get("longitudine"), s -> s.get("indirizzo"))
                .containsExactlyInAnyOrderElementsOf(attese);
        }

        @Test
        @DisplayName("Una lettura di sedi oltre le 100 OPT è respinta; fino a 100 è accettata")
        void limiteDelleSedi() throws Exception {
            List<UUID> cento = new ArrayList<>(opt);
            cento.addAll(esclusi);
            assertThat(cento).hasSize(100);

            mvc.perform(posizioni(cento).with(comeBanco()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(100));
            cento.add(titolare);
            mvc.perform(posizioni(cento).with(comeBanco()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codice").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.messaggio").value("Troppe OPT in una sola richiesta"));
        }
    }

    // Supporto: le richieste HTTP del Banco e la lettura delle risposte.

    private RequestPostProcessor comeBanco() {
        return user(banco.toString()).roles("BANCO");
    }

    /** Corpo di una risposta 200. */
    private String corpo(MockHttpServletRequestBuilder richiesta) throws Exception {
        return mvc.perform(richiesta).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    /** Una OPT su tre ha indicato la sede: le altre vanno sul municipio del loro comune. */
    private static boolean conSede(int i) {
        return i % 3 == 0;
    }

    private static String indirizzoDiProva(int i) {
        return "Via di prova " + i;
    }

    private static double latitudineDiProva(int i) {
        return 40.80 + i * 0.001;
    }

    private static double longitudineDiProva(int i) {
        return 14.20 + i * 0.001;
    }

    private void impostaSede(UUID opt, String indirizzo, double latitudine, double longitudine) {
        jdbc.update("""
                update utenze_profili_opt set sede_indirizzo = ?, sede_latitudine = ?, sede_longitudine = ?
                 where account_id = ?
                """, indirizzo, latitudine, longitudine, opt);
    }

    private UUID optConOfferta(String nome, String comune) {
        UUID id = dati.opt(nome, comune);
        dati.offerta(id, m01);
        return id;
    }

    private List<Map<String, Object>> candidati(UUID richiesta) throws Exception {
        return JsonPath.read(corpo(get("/api/richieste/{id}/candidati", richiesta).with(comeBanco())), "$");
    }

    private List<Map<String, Object>> sedi(List<UUID> opt) throws Exception {
        return JsonPath.read(corpo(posizioni(opt).with(comeBanco())), "$");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> erogatore(Map<String, Object> candidato) {
        return (Map<String, Object>) candidato.get("erogatore");
    }

    private static String testo(Map<String, Object> candidato, String campo) {
        return (String) erogatore(candidato).get(campo);
    }

    private static UUID id(Map<String, Object> candidato, String campo) {
        return UUID.fromString(testo(candidato, campo));
    }

    private static UUID uuid(Map<String, Object> voce, String campo) {
        return UUID.fromString((String) voce.get(campo));
    }

    private ResultActions interpella(UUID richiesta, UUID erogatore, String ambito) throws Exception {
        return mvc.perform(post("/api/richieste/{id}/contatti", richiesta)
            .with(comeBanco()).with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(corpoInterpello(erogatore, ambito)));
    }

    private ResultActions assegna(UUID contatto) throws Exception {
        return mvc.perform(post("/api/contatti-disponibilita/{id}/assegnazione", contatto).with(comeBanco())
            .with(csrf()));
    }

    private static String corpoInterpello(UUID erogatore, String ambito) {
        return "{\"erogatoreId\":\"%s\",\"ambito\":\"%s\"}".formatted(erogatore, ambito);
    }

    private static UUID idContatto(ResultActions interpello) throws Exception {
        String json = interpello.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(json, "$.id"));
    }

    private UUID idContattoInAttesa(UUID richiesta) {
        return jdbc.queryForObject("""
                select id from richieste_contatti_disponibilita where richiesta_id = ? and esito = 'IN_ATTESA'
                """, UUID.class, richiesta);
    }

    private void rispondi(UUID contatto, UUID erogatore, boolean disponibile) throws Exception {
        String ruolo = jdbc.queryForObject("select ruolo from utenze_account where id = ?", String.class, erogatore);
        mvc.perform(post("/api/contatti-disponibilita/{id}/risposta", contatto)
                .with(user(erogatore.toString()).roles(ruolo)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"disponibile\": " + disponibile + "}"))
            .andExpect(status().isOk());
    }

    private String ultimoEsito(UUID richiesta, UUID erogatore) throws Exception {
        String json = corpo(get("/api/richieste/{id}/contatti", richiesta).with(comeBanco()));
        List<String> esiti = JsonPath.read(json, "$[?(@.erogatoreId == '%s')].esito".formatted(erogatore));
        return esiti.getLast();
    }

    private String comandi(UUID richiesta) throws Exception {
        return corpo(get("/api/richieste/{id}/azioni", richiesta).with(comeBanco()));
    }

    private List<String> azioni(UUID richiesta) throws Exception {
        return JsonPath.read(comandi(richiesta), "$.azioni[*].azione");
    }

    private String bloccoDistanza(UUID richiesta) throws Exception {
        return JsonPath.read(comandi(richiesta), "$.bloccoInterpelloADistanza");
    }

    private String motivoBloccoRifiuto(UUID richiesta) throws Exception {
        List<String> motivi = JsonPath.read(comandi(richiesta), "$.azioni[?(@.azione == 'RIFIUTA')].motivoBlocco");
        assertThat(motivi).as("il rifiuto è tra i comandi del Banco").hasSize(1);
        return motivi.getFirst();
    }

    private DocumentoHtml paginaDelBanco(UUID richiesta) throws Exception {
        return DocumentoHtml.di(corpo(get("/richieste/{id}", richiesta).with(comeBanco())));
    }

    private static Optional<Element> elementoConId(DocumentoHtml pagina, String tag, String id) {
        return pagina.tutti(tag).stream().filter(e -> id.equals(e.getAttributeValue("id"))).findFirst();
    }

    private static Element elemento(DocumentoHtml pagina, String tag, String id) {
        return elementoConId(pagina, tag, id).orElseThrow(() -> new AssertionError("manca " + tag + "#" + id));
    }

    private static Optional<Element> sezioneMappa(DocumentoHtml pagina) {
        return elementoConId(pagina, "section", "sezione-mappa-erogatori");
    }

    private static Element contenuto(DocumentoHtml pagina) {
        return elemento(pagina, "main", "contenuto");
    }

    /** I comandi che il dettaglio passa al browser nell'attributo data-azioni del contenuto. */
    private static List<String> azioniDellaPagina(DocumentoHtml pagina) {
        return List.of(contenuto(pagina).getAttributeValue("data-azioni").split(" "));
    }

    private static MockHttpServletRequestBuilder posizioni(List<UUID> ids) {
        var richiesta = get("/api/erogatori/opt/posizioni");
        ids.forEach(id -> richiesta.param("id", id.toString()));
        return richiesta;
    }
}
