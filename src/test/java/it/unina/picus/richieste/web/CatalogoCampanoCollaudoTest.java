package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.text.Normalizer;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.HtmlUtils;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Collaudo di accettazione della technical task #275 (user story #251) sul codice integrato dalla PR #250:
 * scelta del comune campano nella richiesta, conservazione del comune nelle richieste già registrate e
 * distinzione tra stesso comune, comune confinante, contatto in un solo punto e isola nella ricerca degli
 * erogatori del Banco.
 *
 * <p>Completa {@code MigrazioneCatalogoCampaniaTest} (migrazione V27) e
 * {@code CatalogoCampaniaEMappaIntegrazioneTest} (integrazione dei developer): qui si verificano le stesse
 * regole dal punto di vista dei ruoli, via HTTP e sui dati salvati. Tutti i dati sono sintetici.</p>
 */
@IntegrazionePostgresql
@DisplayName("Collaudo del catalogo campano nelle richieste e nella ricerca degli erogatori (#275, US #251)")
class CatalogoCampanoCollaudoTest {

    // Codici ISTAT 2026 usati nel collaudo (fonte: V27__catalogo_comuni_campania.sql).
    private static final String AVERSA = "061005";
    private static final String CASERTA = "061022";
    private static final String CASAGIOVE = "061018";
    private static final String RECALE = "061067";
    private static final String PROCIDA = "063061";
    private static final String MONTE_DI_PROCIDA = "063047";
    private static final String BACOLI = "063006";
    private static final String CAPRI = "063014";
    private static final String ANACAPRI = "063004";
    private static final String ERCOLANO = "063064";
    private static final String SALERNO = "065116";
    private static final Set<String> SIGLE_CAMPANE = Set.of("AV", "BN", "CE", "NA", "SA");

    private static final Instant INVIO = Instant.parse("2026-12-01T09:00:00Z");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private UUID opt;
    private UUID banco;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        opt = dati.opt("OPT Richiedente", "napoli");
        banco = dati.banco("Banco Coordinamento");
    }

    @Nested
    @DisplayName("Criterio 1: da OPT si cerca un comune aggiunto (Aversa), lo si distingue per provincia e dopo l'invio OPT e Banco vedono lo stesso comune")
    class RicercaEInvio {

        @Test
        @DisplayName("Il catalogo esposto alla OPT contiene i 550 comuni ISTAT campani, ognuno con provincia o città metropolitana")
        void catalogoCompletoConProvincia() throws Exception {
            List<Map<String, Object>> istat = comuniIstat();

            assertThat(istat).hasSize(550);
            assertThat(istat).extracting(c -> c.get("codiceIstat")).doesNotHaveDuplicates()
                    .allSatisfy(codice -> assertThat((String) codice).matches("^06[1-5][0-9]{3}$"));
            assertThat(istat).allSatisfy(c -> {
                assertThat((String) c.get("provincia")).isNotBlank();
                assertThat(SIGLE_CAMPANE).contains((String) c.get("siglaProvincia"));
                // In Campania solo Napoli è città metropolitana.
                assertThat(c.get("cittaMetropolitana")).isEqualTo("NA".equals(c.get("siglaProvincia")));
            });

            assertThat(istat).filteredOn(c -> "Aversa".equals(c.get("nome"))).singleElement().satisfies(c -> {
                assertThat(c.get("codice")).isEqualTo(AVERSA);
                assertThat(c.get("codiceIstat")).isEqualTo(AVERSA);
                assertThat(c.get("provincia")).isEqualTo("Caserta");
                assertThat(c.get("siglaProvincia")).isEqualTo("CE");
                assertThat(c.get("cittaMetropolitana")).isEqualTo(false);
            });
        }

        @Test
        @DisplayName("Cercando per nome i risultati simili si distinguono dalla provincia, nel catalogo e nel modulo della nuova richiesta")
        void risultatiSimiliDistintiDallaProvincia() throws Exception {
            List<Map<String, Object>> istat = comuniIstat();

            assertThat(cerca(istat, "aversa")).containsOnly(
                    Map.entry("Aversa", "CE"), Map.entry("Gricignano di Aversa", "CE"),
                    Map.entry("San Cipriano d'Aversa", "CE"));
            assertThat(cerca(istat, "San Giorgio")).containsOnly(
                    Map.entry("San Giorgio a Cremano", "NA"), Map.entry("San Giorgio del Sannio", "BN"),
                    Map.entry("San Giorgio La Molara", "BN"), Map.entry("Castel San Giorgio", "SA"));

            // Nel modulo reale ogni voce simile porta, sulla stessa option, il codice del proprio comune.
            Map<String, Opzione> modulo = opzioniComune();
            for (String nome : List.of("Aversa", "Gricignano di Aversa", "San Cipriano d'Aversa", "San Giorgio a Cremano",
                    "San Giorgio del Sannio", "San Giorgio La Molara", "Castel San Giorgio")) {
                Map<String, Object> comune = perNome(istat, nome);
                assertThat(modulo.get(etichetta(comune))).as("option di %s", nome)
                        .isEqualTo(new Opzione((String) comune.get("codice"), nome, territorio(comune)));
            }
            assertThat(modulo.get("Aversa — Provincia di Caserta (CE)").valore()).isEqualTo(AVERSA);
            assertThat(modulo.get("Gricignano di Aversa — Provincia di Caserta (CE)").valore()).isEqualTo("061043");
        }

        @Test
        @DisplayName("Ogni option del select comuneCodice porta sullo stesso elemento codice, nome e provincia del proprio comune")
        void moduloConTuttiIComuni() throws Exception {
            List<Map<String, Object>> istat = comuniIstat();
            Map<String, Opzione> modulo = opzioniComune();

            assertThat(istat).allSatisfy(c -> assertThat(modulo.get(etichetta(c)))
                    .as("option «%s»", etichetta(c))
                    .isEqualTo(new Opzione((String) c.get("codice"), (String) c.get("nome"), territorio(c))));
            assertThat(modulo.values()).extracting(Opzione::valore).as("nessun codice su due option")
                    .doesNotHaveDuplicates();
        }

        @Test
        @DisplayName("Inviando il valore dell'option «Aversa — Provincia di Caserta (CE)» la richiesta è salvata con Aversa e OPT e Banco la leggono uguale")
        void invioAversaStessoComunePerOptEBanco() throws Exception {
            // Il codice inviato è quello che il modulo reale associa all'etichetta scelta, non una costante del test.
            String valoreScelto = opzioniComune().get("Aversa — Provincia di Caserta (CE)").valore();

            UUID richiesta = invia(valoreScelto).andExpect(status().isCreated()).andReturn()
                    .getResponse().getContentAsString().transform(json -> UUID.fromString(JsonPath.read(json, "$.id")));

            assertThat(comuneSalvato(richiesta)).isEqualTo(AVERSA);
            for (var lettore : List.of(Map.entry(opt, "OPT"), Map.entry(banco, "BANCO"))) {
                mvc.perform(get("/api/richieste/{id}", richiesta)
                                .with(user(lettore.getKey().toString()).roles(lettore.getValue())))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.comuneCodice").value(AVERSA));
                mvc.perform(get("/richieste/{id}", richiesta)
                                .with(user(lettore.getKey().toString()).roles(lettore.getValue())))
                        .andExpect(status().isOk())
                        .andExpect(content().string(containsString("Aversa (CE)")));
            }
            mvc.perform(get("/richieste/{id}", richiesta).with(user(banco.toString()).roles("BANCO")))
                    .andExpect(content().string(containsString("data-comune-codice=\"061005\"")))
                    .andExpect(content().string(containsString("data-comune-istat=\"061005\"")))
                    .andExpect(content().string(containsString("data-comune-nome=\"Aversa\"")))
                    .andExpect(content().string(containsString("data-comune-territorio=\"Provincia di Caserta (CE)\"")));
        }

        @ParameterizedTest(name = "ISTAT {0} salvato come {1}")
        @CsvSource({"063049, napoli", "063059, portici", "063060, pozzuoli"})
        @DisplayName("Il codice ISTAT di un comune con codice storico viene salvato come comune canonico del catalogo")
        void codiceIstatSalvatoComeComuneCanonico(String codiceIstat, String canonico) throws Exception {
            UUID richiesta = invia(codiceIstat).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").isNotEmpty()).andReturn()
                    .getResponse().getContentAsString().transform(json -> UUID.fromString(JsonPath.read(json, "$.id")));

            assertThat(comuneSalvato(richiesta)).isEqualTo(canonico);
            mvc.perform(get("/api/richieste/{id}", richiesta).with(user(banco.toString()).roles("BANCO")))
                    .andExpect(jsonPath("$.comuneCodice").value(canonico));
            mvc.perform(get("/richieste/{id}", richiesta).with(user(banco.toString()).roles("BANCO")))
                    .andExpect(content().string(containsString("data-comune-istat=\"" + codiceIstat + "\"")));
        }

        @ParameterizedTest(name = "comune \"{0}\"")
        @ValueSource(strings = {"058091", "061999", "Aversa", "aversa", "06100", ""})
        @DisplayName("Un comune fuori dalla Campania, inesistente o indicato per nome è respinto e non registra nulla")
        void comuneFuoriCatalogoRespinto(String comune) throws Exception {
            invia(comune).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.comuneCodice").isString());

            assertThat(jdbc.queryForObject("select count(*) from richieste where titolare_id = ?", Integer.class, opt))
                    .isZero();
        }
    }

    @Nested
    @DisplayName("Criterio 2: una richiesta registrata prima della migrazione con un codice storico mantiene il comune corretto")
    class RichiesteStoriche {

        @ParameterizedTest(name = "{0} → {2} ({1})")
        @CsvSource({"napoli, 063049, Napoli", "portici, 063059, Portici", "pozzuoli, 063060, Pozzuoli"})
        @DisplayName("Il dettaglio per OPT e Banco mostra il comune del codice storico con il suo codice ISTAT")
        void dettaglioConComuneStorico(String codiceStorico, String codiceIstat, String nome) throws Exception {
            UUID richiesta = dati.richiesta(opt, m01, codiceStorico, "PRESA_IN_CARICO", INVIO);

            for (var lettore : List.of(Map.entry(opt, "OPT"), Map.entry(banco, "BANCO"))) {
                mvc.perform(get("/api/richieste/{id}", richiesta)
                                .with(user(lettore.getKey().toString()).roles(lettore.getValue())))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.comuneCodice").value(codiceStorico));
                mvc.perform(get("/richieste/{id}", richiesta)
                                .with(user(lettore.getKey().toString()).roles(lettore.getValue())))
                        .andExpect(status().isOk())
                        .andExpect(content().string(containsString(nome + " (NA)")));
            }
            mvc.perform(get("/richieste/{id}", richiesta).with(user(banco.toString()).roles("BANCO")))
                    .andExpect(content().string(containsString("data-comune-codice=\"" + codiceStorico + "\"")))
                    .andExpect(content().string(containsString("data-comune-istat=\"" + codiceIstat + "\"")))
                    .andExpect(content().string(containsString("data-comune-nome=\"" + nome + "\"")));
            assertThat(comuneSalvato(richiesta)).as("la lettura non riscrive il comune salvato").isEqualTo(codiceStorico);
        }

        @Test
        @DisplayName("Su una richiesta storica di Portici la ricerca usa le adiacenze del catalogo nuovo, anche verso codici storici")
        void ricercaErogatoriSuRichiestaStorica() throws Exception {
            UUID richiesta = dati.richiesta(opt, m01, "portici", "PRESA_IN_CARICO", INVIO);
            UUID stesso = dati.operatore("Operatore Portici", "INTERNO_BANCO", "portici", false, m01);
            UUID ercolano = dati.opt("OPT Ercolano", ERCOLANO);
            dati.offerta(ercolano, m01);
            UUID napoli = dati.operatore("Operatore Napoli", "INTERNO_BANCO", "napoli", false, m01);
            UUID pozzuoli = dati.operatore("Operatore Pozzuoli", "INTERNO_BANCO", "pozzuoli", false, m01);

            Map<UUID, String> trovati = candidati(richiesta);

            assertThat(trovati).containsExactlyInAnyOrderEntriesOf(Map.of(
                    stesso, "STESSO_COMUNE", ercolano, "COMUNE_LIMITROFO", napoli, "COMUNE_LIMITROFO"));
            assertThat(trovati).doesNotContainKey(pozzuoli);
        }
    }

    @Nested
    @DisplayName("Criterio 3: il Banco distingue stesso comune, comune confinante, contatto in un solo punto e isola senza adiacenze")
    class RicercaTerritoriale {

        @Test
        @DisplayName("Premessa: il catalogo registra i confini usati nel collaudo")
        void adiacenzeDelCollaudo() {
            assertThat(adiacenti(CASERTA)).contains(CASAGIOVE).doesNotContain(RECALE);
            assertThat(adiacenti(RECALE)).contains(CASAGIOVE).doesNotContain(CASERTA);
            assertThat(adiacenti(PROCIDA)).isEmpty();
            assertThat(adiacenti(CAPRI)).containsExactly(ANACAPRI);
            assertThat(adiacenti("portici")).contains("napoli", ERCOLANO).doesNotContain("pozzuoli");
        }

        @Test
        @DisplayName("Richiesta a Caserta: stesso comune e confinante compaiono, Recale (un solo punto) e un comune lontano no")
        void casertaConfinanteEContattoInUnPunto() throws Exception {
            var erogatori = erogatoriCasertani();
            UUID salerno = dati.operatore("Operatore Salerno", "INTERNO_BANCO", SALERNO, false, m01);
            UUID richiesta = dati.richiesta(opt, m01, CASERTA, "PRESA_IN_CARICO", INVIO);

            Map<UUID, String> trovati = candidati(richiesta);

            assertThat(trovati).containsExactlyInAnyOrderEntriesOf(Map.of(
                    erogatori.caserta(), "STESSO_COMUNE", erogatori.casagiove(), "COMUNE_LIMITROFO"));
            assertThat(trovati).doesNotContainKeys(erogatori.recale(), salerno);
            assertThat(comuniDeiCandidati(richiesta)).containsExactlyInAnyOrderEntriesOf(Map.of(
                    erogatori.caserta(), CASERTA, erogatori.casagiove(), CASAGIOVE));
        }

        @Test
        @DisplayName("La regola è simmetrica: da Recale Caserta non è confinante, Casagiove sì")
        void contattoInUnPuntoSimmetrico() throws Exception {
            var erogatori = erogatoriCasertani();
            UUID richiesta = dati.richiesta(opt, m01, RECALE, "PRESA_IN_CARICO", INVIO);

            assertThat(candidati(richiesta)).containsExactlyInAnyOrderEntriesOf(Map.of(
                    erogatori.recale(), "STESSO_COMUNE", erogatori.casagiove(), "COMUNE_LIMITROFO"));
        }

        @Test
        @DisplayName("Il Banco non può interpellare come confinante un erogatore che tocca il confine in un solo punto")
        void interpelloRespintoPerContattoInUnPunto() throws Exception {
            var erogatori = erogatoriCasertani();
            UUID richiesta = dati.richiesta(opt, m01, CASERTA, "PRESA_IN_CARICO", INVIO);

            interpella(richiesta, erogatori.recale(), "COMUNE_LIMITROFO")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.contatto").isString());
            interpella(richiesta, erogatori.casagiove(), "STESSO_COMUNE")
                    .andExpect(status().isBadRequest());
            assertThat(dati.contatti(richiesta)).isZero();

            // Controprova: il confinante vero è accettato con il suo ambito.
            interpella(richiesta, erogatori.casagiove(), "COMUNE_LIMITROFO").andExpect(status().isCreated());
            assertThat(dati.contatti(richiesta)).isEqualTo(1);
        }

        @Test
        @DisplayName("Isola senza adiacenze (Procida): solo gli erogatori dell'isola, nessuno della costa di fronte")
        void isolaSenzaAdiacenze() throws Exception {
            UUID procida = dati.operatore("Operatore Procida", "INTERNO_BANCO", PROCIDA, false, m01);
            UUID monteDiProcida = dati.operatore("Operatore Monte di Procida", "INTERNO_BANCO", MONTE_DI_PROCIDA, false,
                    m01);
            UUID bacoli = dati.opt("OPT Bacoli", BACOLI);
            dati.offerta(bacoli, m01);
            UUID richiesta = dati.richiesta(opt, m01, PROCIDA, "PRESA_IN_CARICO", INVIO);

            assertThat(candidati(richiesta)).containsExactlyEntriesOf(Map.of(procida, "STESSO_COMUNE"));
            interpella(richiesta, monteDiProcida, "COMUNE_LIMITROFO").andExpect(status().isBadRequest());
            assertThat(dati.contatti(richiesta)).isZero();
        }

        @Test
        @DisplayName("Isola senza erogatori: la ricerca risponde con un elenco vuoto, non con un errore")
        void isolaSenzaErogatori() throws Exception {
            dati.operatore("Operatore Monte di Procida", "INTERNO_BANCO", MONTE_DI_PROCIDA, false, m01);
            UUID richiesta = dati.richiesta(opt, m01, PROCIDA, "PRESA_IN_CARICO", INVIO);

            mvc.perform(get("/api/richieste/{id}/candidati", richiesta).with(user(banco.toString()).roles("BANCO")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(0));
        }

        @Test
        @DisplayName("Isola con un confine interno (Capri): Anacapri è confinante, la terraferma no")
        void isolaConConfineInterno() throws Exception {
            UUID anacapri = dati.operatore("Operatore Anacapri", "INTERNO_BANCO", ANACAPRI, false, m01);
            UUID napoli = dati.operatore("Operatore Napoli", "INTERNO_BANCO", "napoli", false, m01);
            UUID richiesta = dati.richiesta(opt, m01, CAPRI, "PRESA_IN_CARICO", INVIO);

            Map<UUID, String> trovati = candidati(richiesta);

            assertThat(trovati).containsExactlyEntriesOf(Map.of(anacapri, "COMUNE_LIMITROFO"));
            assertThat(trovati).doesNotContainKey(napoli);
        }
    }

    // ---- supporto ----

    private record ErogatoriCasertani(UUID caserta, UUID casagiove, UUID recale) {}

    /** Un operatore a Caserta e due OPT con offerta attiva: Casagiove (confinante) e Recale (un solo punto). */
    private ErogatoriCasertani erogatoriCasertani() {
        UUID caserta = dati.operatore("Operatore Caserta", "INTERNO_BANCO", CASERTA, false, m01);
        UUID casagiove = dati.opt("OPT Casagiove", CASAGIOVE);
        dati.offerta(casagiove, m01);
        UUID recale = dati.opt("OPT Recale", RECALE);
        dati.offerta(recale, m01);
        return new ErogatoriCasertani(caserta, casagiove, recale);
    }

    private ResultActions invia(String comune) throws Exception {
        return mvc.perform(post("/api/richieste")
                .with(user(opt.toString()).roles("OPT")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"misuraId":%d,"tipoDestinatario":"PERSONA","comuneCodice":"%s","description":"Richiesta sintetica di collaudo"}
                        """.formatted(m01, comune)));
    }

    private ResultActions interpella(UUID richiesta, UUID erogatore, String ambito) throws Exception {
        return mvc.perform(post("/api/richieste/{id}/contatti", richiesta)
                .with(user(banco.toString()).roles("BANCO")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"erogatoreId\":\"%s\",\"ambito\":\"%s\"}".formatted(erogatore, ambito)));
    }

    /** Candidati della richiesta per il Banco: account → ambito, verificando che nessun erogatore sia ripetuto. */
    private Map<UUID, String> candidati(UUID richiesta) throws Exception {
        return daiCandidati(richiesta, "ambito");
    }

    private Map<UUID, String> comuniDeiCandidati(UUID richiesta) throws Exception {
        return daiCandidati(richiesta, "comuneCodice");
    }

    private Map<UUID, String> daiCandidati(UUID richiesta, String campo) throws Exception {
        String json = mvc.perform(get("/api/richieste/{id}/candidati", richiesta)
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> account = JsonPath.read(json, "$[*].erogatore.accountId");
        List<String> valori = JsonPath.read(json, "$[*].erogatore." + campo);
        assertThat(account).as("un erogatore compare una sola volta").doesNotHaveDuplicates();
        Map<UUID, String> risultato = new LinkedHashMap<>();
        for (int i = 0; i < account.size(); i++) {
            risultato.put(UUID.fromString(account.get(i)), valori.get(i));
        }
        return risultato;
    }

    /** Comuni ISTAT del catalogo letti come li legge la OPT (escluso il comune tecnico delle fixture). */
    private List<Map<String, Object>> comuniIstat() throws Exception {
        String json = mvc.perform(get("/api/catalogo/comuni").with(user(opt.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> comuni = JsonPath.read(json, "$");
        return comuni.stream().filter(c -> c.get("codiceIstat") != null).toList();
    }

    /** Una option del select dei comuni: valore inviato, {@code data-nome} e {@code data-territorio}. */
    private record Opzione(String valore, String nome, String territorio) {}

    private static final Pattern SELECT_COMUNE = Pattern.compile(
            "<select\\b[^>]*\\bname=\"comuneCodice\"[^>]*>(.*?)</select>", Pattern.DOTALL);
    private static final Pattern OPTION = Pattern.compile("<option\\b([^>]*)>(.*?)</option>", Pattern.DOTALL);

    /**
     * Legge le option del {@code select[name=comuneCodice]} restituito da {@code GET /richieste/nuova}: etichetta
     * visibile → valore e attributi della stessa option. Il valore inviato è legato all'etichetta che l'OPT vede.
     */
    private Map<String, Opzione> opzioniComune() throws Exception {
        String pagina = mvc.perform(get("/richieste/nuova").with(user(opt.toString()).roles("OPT")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Matcher select = SELECT_COMUNE.matcher(pagina);
        assertThat(select.find()).as("select[name=comuneCodice] nel modulo").isTrue();
        String opzioni = select.group(1);
        assertThat(select.find()).as("un solo select[name=comuneCodice]").isFalse();

        Map<String, Opzione> risultato = new LinkedHashMap<>();
        Matcher option = OPTION.matcher(opzioni);
        while (option.find()) {
            String valore = attributo(option.group(1), "value");
            if (valore == null || valore.isEmpty()) {
                continue; // voce «Seleziona un comune»
            }
            String etichetta = HtmlUtils.htmlUnescape(option.group(2)).strip();
            Opzione letta = new Opzione(valore, attributo(option.group(1), "data-nome"),
                    attributo(option.group(1), "data-territorio"));
            assertThat(risultato.put(etichetta, letta)).as("etichetta ripetuta: %s", etichetta).isNull();
        }
        return risultato;
    }

    private static String attributo(String attributi, String nome) {
        Matcher m = Pattern.compile("(?:^|\\s)" + Pattern.quote(nome) + "=\"([^\"]*)\"").matcher(attributi);
        return m.find() ? HtmlUtils.htmlUnescape(m.group(1)) : null;
    }

    private static Map<String, Object> perNome(List<Map<String, Object>> comuni, String nome) {
        return comuni.stream().filter(c -> nome.equals(c.get("nome"))).findFirst()
                .orElseThrow(() -> new AssertionError("comune assente dal catalogo: " + nome));
    }

    /** Stessa ricerca del campo comune: per parte del nome, senza maiuscole né accenti. */
    private static Map<String, String> cerca(List<Map<String, Object>> comuni, String testo) {
        String cercato = normalizza(testo);
        return comuni.stream().filter(c -> normalizza((String) c.get("nome")).contains(cercato))
                .collect(Collectors.toMap(c -> (String) c.get("nome"), c -> (String) c.get("siglaProvincia")));
    }

    private static String normalizza(String testo) {
        return Normalizer.normalize(Objects.toString(testo, ""), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ITALIAN).strip();
    }

    /** Stessa descrizione di {@code CatalogoApi.Comune#descrizioneTerritoriale}, ricavata dai dati del catalogo. */
    private static String territorio(Map<String, Object> comune) {
        String prefisso = Boolean.TRUE.equals(comune.get("cittaMetropolitana")) ? "Città metropolitana di " : "Provincia di ";
        return prefisso + comune.get("provincia") + " (" + comune.get("siglaProvincia") + ")";
    }

    private static String etichetta(Map<String, Object> comune) {
        return comune.get("nome") + " — " + territorio(comune);
    }

    private String comuneSalvato(UUID richiesta) {
        return jdbc.queryForObject("select comune_codice from richieste where id = ?", String.class, richiesta);
    }

    private List<String> adiacenti(String comune) {
        return jdbc.queryForList("""
                select case when comune_a = ? then comune_b else comune_a end
                from catalogo_adiacenze where comune_a = ? or comune_b = ?
                """, String.class, comune, comune, comune);
    }
}
