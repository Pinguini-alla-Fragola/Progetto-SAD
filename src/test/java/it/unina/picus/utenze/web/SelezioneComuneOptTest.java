package it.unina.picus.utenze.web;

import static it.unina.picus.utenze.web.OperatoriDiProva.json;
import static it.unina.picus.utenze.web.OperatoriDiProva.ultimoLink;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.HtmlUtils;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.InvioEmail;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RiferimentiCatalogo.ComuneSelezionabile;

/*
 Collaudo automatico della selezione del comune ISTAT nella creazione manuale delle OPT (task #279, storia #255),
 sul codice consegnato con la #250 (task di sviluppo #278). Gira su PostgreSQL 17 in Docker con il catalogo completo
 della migrazione V27, quindi i comuni sono quelli veri della Campania e non un campione.
 Come in CreazioneManualeOptTest, il Banco entra con il login JSON reale e ogni richiesta passa dalla catena di
 sicurezza; lo spy di InvioEmail è dichiarato allo stesso modo per riusare lo stesso contesto Spring.
 Ogni tentativo respinto confronta i conteggi di account, profili OPT e link prima e dopo la richiesta e verifica
 che non sia partita alcuna email: «nessuna utenza viene creata» vale anche per i dati collegati.
 La parte da interfaccia (ricerca per nome, testo digitato senza selezione) è coperta dai test JavaScript
 campo-comune.test.mjs e nuova-opt.test.mjs; qui si verifica ciò che arriva al server.
 Tutti i dati sono inventati: email sul dominio riservato picus.test e codici fiscali solo formalmente validi.
 */
@IntegrazionePostgresql
@DisplayName("Selezione del comune ISTAT nella creazione manuale delle OPT (#279, storia #255)")
class SelezioneComuneOptTest {

    private static final String PASSWORD_UTENTI = "Password-di-prova-279";
    private static final String CF_NUMERICO = "80012345676";

    /** Comuni campani nel catalogo ISTAT del 1° gennaio 2026 (V27): 547 nuovi più Napoli, Portici e Pozzuoli. */
    private static final int COMUNI_CAMPANI = 550;

    private static final String COMUNE_NON_VALIDO = "Il comune selezionato non è valido.";
    private static final String COMUNE_OBBLIGATORIO = "Il comune è obbligatorio.";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private LimitatoreAccessi limitatoreAccessi;

    @Autowired
    private RiferimentiCatalogo catalogo;

    @MockitoSpyBean
    private InvioEmail posta;

    private MockHttpSession banco;

    @BeforeEach
    void prepara() throws Exception {
        new DatiSintetici(jdbc).svuota();
        limitatoreAccessi.azzeraTutto();
        banco = sessioneDopoAccesso(inserisciBanco("banco-279@picus.test"));
    }

    @Nested
    @DisplayName("Criterio 1: il modulo «Nuova organizzazione partner» propone tutti i comuni campani, distinti per provincia o città metropolitana")
    class CatalogoNelModulo {

        @Test
        @DisplayName("La dashboard del Banco riceve tutti i 550 comuni campani del catalogo ISTAT, ciascuno con il riferimento territoriale")
        void dashboardConTuttiIComuniCampani() throws Exception {
            List<ComuneSelezionabile> comuni = comuniDellaDashboard();
            List<String> ufficiali = jdbc.queryForList(
                "select codice from catalogo_comuni where codice_istat is not null", String.class);

            assertThat(ufficiali).hasSize(COMUNI_CAMPANI);
            // Oltre ai comuni ufficiali c'è solo il comune sintetico che DatiSintetici aggiunge per altri test.
            assertThat(comuni).extracting(ComuneSelezionabile::codice).doesNotHaveDuplicates()
                .containsAll(ufficiali)
                .containsExactlyInAnyOrderElementsOf(
                    jdbc.queryForList("select codice from catalogo_comuni", String.class));
            List<ComuneSelezionabile> campani = comuni.stream()
                .filter(comune -> ufficiali.contains(comune.codice())).toList();
            assertThat(campani).hasSize(COMUNI_CAMPANI).allSatisfy(comune -> {
                assertThat(comune.descrizioneTerritoriale())
                    .as("riferimento territoriale di %s", comune.nome())
                    .matches("(Provincia di|Città metropolitana di) .+ \\([A-Z]{2}\\)");
                assertThat(comune.etichettaCompleta())
                    .isEqualTo(comune.nome() + " — " + comune.descrizioneTerritoriale());
            });
            // Le cinque province campane sono tutte rappresentate;
            assertThat(campani).extracting(ComuneSelezionabile::descrizioneTerritoriale)
                .contains("Provincia di Avellino (AV)", "Provincia di Benevento (BN)", "Provincia di Caserta (CE)",
                    "Città metropolitana di Napoli (NA)", "Provincia di Salerno (SA)");
        }

        @Test
        @DisplayName("Il <select> del modulo ha un'opzione vuota più un'opzione per ogni comune, con codice di catalogo ed etichetta territoriale")
        void selectDelModuloConCodiceEdEtichetta() throws Exception {
            MvcResult dashboard = dashboardBanco();
            List<OpzioneComune> opzioni = opzioniComune(selectComuneNuovaOpt(dashboard));
            List<String> attesi = jdbc.queryForList("select codice from catalogo_comuni", String.class);

            assertThat(opzioni).first().isEqualTo(new OpzioneComune("", "Seleziona un comune"));
            List<OpzioneComune> comuni = opzioni.subList(1, opzioni.size());
            // Ogni codice del catalogo compare una e una sola volta: un comune omesso e sostituito da un duplicato
            // cambierebbe l'insieme dei valori pur lasciando invariato il numero delle opzioni.
            assertThat(comuni).extracting(OpzioneComune::valore)
                .doesNotHaveDuplicates()
                .doesNotContain("")
                .containsExactlyInAnyOrderElementsOf(attesi)
                .hasSizeGreaterThan(COMUNI_CAMPANI);
            // Ogni opzione mostra l'etichetta del proprio comune, non quella di un altro.
            Map<String, String> etichette = comuni.stream()
                .collect(Collectors.toMap(OpzioneComune::valore, OpzioneComune::etichetta));
            Map<String, String> etichetteAttese = comuniDi(dashboard).stream()
                .collect(Collectors.toMap(ComuneSelezionabile::codice, ComuneSelezionabile::etichettaCompleta));
            assertThat(etichette).isEqualTo(etichetteAttese);
            // Omonimi parziali: la ricerca «San Nicola» restituisce tre comuni di province diverse.
            assertThat(etichette)
                .containsEntry("064085", "San Nicola Baronia — Provincia di Avellino (AV)")
                .containsEntry("061078", "San Nicola la Strada — Provincia di Caserta (CE)")
                .containsEntry("062067", "San Nicola Manfredi — Provincia di Benevento (BN)")
                // I tre comuni storici restano con il codice interno usato dai profili già registrati.
                .containsEntry("napoli", "Napoli — Città metropolitana di Napoli (NA)")
                .containsEntry("063061", "Procida — Città metropolitana di Napoli (NA)")
                .doesNotContainKey("063049");
        }

        @Test
        @DisplayName("Ogni codice proposto nel modulo è accettato dal server come codice canonico del comune")
        void ogniCodiceSelezionabileEAccettatoDalServer() throws Exception {
            List<String> rifiutati = comuniDellaDashboard().stream()
                .map(ComuneSelezionabile::codice)
                .filter(codice -> !catalogo.codiceComuneCanonico(codice).filter(codice::equals).isPresent())
                .toList();

            assertThat(rifiutati).as("codici proposti che il server non riconosce come canonici").isEmpty();
        }
    }

    @Nested
    @DisplayName("Criterio 2: con un comune del catalogo la OPT è associata al suo codice canonico, il nome compare nell'elenco account e l'invito segue la #44")
    class CreazioneConComuneSelezionato {

        @Test
        @DisplayName("Cerca «San Nicola», sceglie quello in provincia di Caserta e crea la OPT associata a quel comune")
        void scegliePerNomeEProvinciaECrea() throws Exception {
            ComuneSelezionabile scelto = comuniDellaDashboard().stream()
                .filter(comune -> comune.nome().startsWith("San Nicola"))
                .filter(comune -> comune.descrizioneTerritoriale().contains("(CE)"))
                .findFirst().orElseThrow();
            String email = "opt-san-nicola@picus.test";

            UUID id = creaOpt(modulo("OPT-279-SNS", "OPT San Nicola", email, scelto.codice()));

            assertThat(comuneSalvato(id)).isEqualTo("061078");
            assertThat(comuneNellElencoAccount(id)).isEqualTo("San Nicola la Strada");
            invitoSpeditoUnaVolta(email, "OPT San Nicola");
        }

        @ParameterizedTest(name = "inviato \"{0}\" → salvato \"{1}\", mostrato \"{2}\"")
        @CsvSource({
            "061005, 061005, Aversa",
            "064085, 064085, San Nicola Baronia",
            "063061, 063061, Procida",
            "napoli, napoli, Napoli",
            // Il codice ISTAT di un comune storico è ricondotto al codice interno, senza duplicare il comune.
            "063049, napoli, Napoli",
            "063059, portici, Portici"
        })
        @DisplayName("Salva il codice canonico del catalogo e mostra il nome del comune nell'elenco account")
        void salvaIlCodiceCanonicoEMostraIlNome(String inviato, String canonico, String nome) throws Exception {
            String email = "opt-" + inviato + "@picus.test";

            UUID id = creaOpt(modulo("OPT-279-" + inviato.toUpperCase(), "OPT " + nome, email, inviato));

            assertThat(comuneSalvato(id)).isEqualTo(canonico);
            assertThat(comuneNellElencoAccount(id)).isEqualTo(nome);
            assertThat(conta("select count(*) from utenze_account where ruolo = 'OPT'")).isEqualTo(1);
            invitoSpeditoUnaVolta(email, "OPT " + nome);
        }

        @Test
        @DisplayName("Il comune può arrivare anche nel campo alternativo comuneCodice")
        void campoAlternativoComuneCodice() throws Exception {
            Map<String, Object> modulo = modulo("OPT-279-ALT", "OPT Campo Alternativo", "alternativo@picus.test", null);
            modulo.remove("comune");
            modulo.put("comuneCodice", "061005");

            UUID id = creaOpt(modulo);

            assertThat(comuneSalvato(id)).isEqualTo("061005");
        }

        @Test
        @DisplayName("Dopo un comune rifiutato, la stessa OPT si crea scegliendo un comune del catalogo")
        void moduloCorrettoDopoUnComuneRifiutato() throws Exception {
            creaComeBanco(modulo("OPT-279-RIPROVA", "OPT Riprova", "riprova-279@picus.test", "Aversa"))
                .andExpect(status().isBadRequest());

            UUID id = creaOpt(modulo("OPT-279-RIPROVA", "OPT Riprova", "riprova-279@picus.test", "061005"));

            assertThat(comuneSalvato(id)).isEqualTo("061005");
            assertThat(conta("select count(*) from utenze_account where email = 'riprova-279@picus.test'")).isEqualTo(1);
            invitoSpeditoUnaVolta("riprova-279@picus.test", "OPT Riprova");
        }
    }

    @Nested
    @DisplayName("Criterio 3: con un comune mancante, un testo non selezionato o un identificativo inesistente l'errore è sul campo Comune e nessuna utenza viene creata")
    class SelezioniNonValide {

        @ParameterizedTest(name = "comune \"{0}\"")
        @ValueSource(strings = {
            "999999",                                   // sei cifre, nessun comune ISTAT
            "063999",                                   // prefisso della città metropolitana, comune inesistente
            "058091",                                   // codice ISTAT reale ma fuori dalla Campania (Roma)
            "99999",                                    // cinque cifre: neppure 099999 esiste
            "0610051",                                  // sette cifre
            "Aversa",                                   // nome digitato senza scegliere dall'elenco
            "Procida",
            "San Nicola",                               // ricerca parziale e ambigua
            "Aversa — Provincia di Caserta (CE)",       // etichetta mostrata al posto del codice
            "aversa",
            "061005;063049"                             // due codici nello stesso campo
        })
        @DisplayName("Identificativo sconosciuto inviato direttamente all'API: 400 sul campo comune, nessun account e nessuna email")
        void identificativoSconosciuto(String comune) throws Exception {
            String email = "rifiutata-279@picus.test";
            Conteggi prima = conteggi();

            creaComeBanco(modulo("OPT-279-RIF", "OPT Rifiutata", email, comune))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.comune").value(COMUNE_NON_VALIDO))
                .andExpect(jsonPath("$.messaggio").value(COMUNE_NON_VALIDO));

            nessunEffetto(prima);
            assertThat(conta("select count(*) from utenze_account where email = ?", email)).isZero();
            assertThat(conta("select count(*) from utenze_profili_opt where codice_struttura = 'OPT-279-RIF'")).isZero();
        }

        @ParameterizedTest(name = "comune = [{0}]")
        @ValueSource(strings = { "", "   " })
        @DisplayName("Comune vuoto, come quando il modulo è inviato senza scelta: 400 sul campo comune")
        void comuneVuoto(String comune) throws Exception {
            Conteggi prima = conteggi();

            creaComeBanco(modulo("OPT-279-VUOTO", "OPT Senza Comune", "senza-comune@picus.test", comune))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.comune").value(COMUNE_OBBLIGATORIO));

            nessunEffetto(prima);
        }

        @Test
        @DisplayName("Identificativo sconosciuto nel campo alternativo comuneCodice: l'errore resta sul campo comune")
        void identificativoSconosciutoNelCampoAlternativo() throws Exception {
            Map<String, Object> modulo = modulo("OPT-279-ALT", "OPT Alternativa", "alternativa@picus.test", "");
            modulo.put("comuneCodice", "999999");
            Conteggi prima = conteggi();

            creaComeBanco(modulo)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.comune").value(COMUNE_NON_VALIDO))
                .andExpect(jsonPath("$.campi.comuneCodice").doesNotExist());

            nessunEffetto(prima);
        }

        @Test
        @DisplayName("Comune sconosciuto con un comuneCodice valido: vale il campo comune, quindi la creazione è respinta")
        void comuneSconosciutoNonRipiegaSulCampoAlternativo() throws Exception {
            Map<String, Object> modulo = modulo("OPT-279-PREC", "OPT Precedenza", "precedenza@picus.test", "999999");
            modulo.put("comuneCodice", "061005");
            Conteggi prima = conteggi();

            creaComeBanco(modulo)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.comune").value(COMUNE_NON_VALIDO));

            nessunEffetto(prima);
        }

        @Test
        @DisplayName("Codice di comune oltre i 50 caratteri: 400 sul campo comune senza interrogare il catalogo")
        void codiceTroppoLungo() throws Exception {
            Conteggi prima = conteggi();

            creaComeBanco(modulo("OPT-279-LUNGO", "OPT Codice Lungo", "codice-lungo@picus.test", "0".repeat(51)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.comune").exists());

            nessunEffetto(prima);
        }

        @Test
        @DisplayName("Codice ISTAT inviato come numero JSON invece che come testo: 400 sul campo comune")
        void codiceNonTestuale() throws Exception {
            Map<String, Object> modulo = modulo("OPT-279-NUM", "OPT Codice Numerico", "codice-numerico@picus.test", null);
            modulo.put("comune", 61005);
            Conteggi prima = conteggi();

            creaComeBanco(modulo)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.comune").exists());

            nessunEffetto(prima);
        }
    }

    @Nested
    @DisplayName("Da confermare con il PO: valori che non sono codici del catalogo ma vengono ricondotti a un comune esistente")
    class ComportamentiDaConfermare {

        /*
         Questi casi documentano il comportamento attuale del server, non un requisito: il terzo criterio della #255
         chiede di rifiutare un identificativo inesistente. Dall'interfaccia non si verificano, perché il modulo invia
         sempre il codice dell'opzione scelta; arrivano solo chiamando l'API direttamente. Se il PO decide che vanno
         rifiutati, basta spostarli fra gli identificativi sconosciuti di SelezioniNonValide.
         */

        @ParameterizedTest(name = "comune \"{0}\" → \"{1}\"")
        @CsvSource({ "Napoli, napoli", "PORTICI, portici", "Pozzuoli, pozzuoli" })
        @DisplayName("Nome digitato di un comune storico: il codice è portato in minuscolo e coincide con il codice interno")
        void nomeDiUnComuneStorico(String inviato, String canonico) throws Exception {
            UUID id = creaOpt(modulo("OPT-279-STORICO", "OPT Nome Storico", "nome-storico@picus.test", inviato));

            assertThat(comuneSalvato(id)).isEqualTo(canonico);
        }

        @Test
        @DisplayName("Codice ISTAT senza lo zero iniziale (61005): ricondotto ad Aversa come nell'importazione CSV")
        void codiceIstatSenzaZeroIniziale() throws Exception {
            UUID id = creaOpt(modulo("OPT-279-ZERO", "OPT Senza Zero", "senza-zero@picus.test", "61005"));

            assertThat(comuneSalvato(id)).isEqualTo("061005");
        }
    }

    @Nested
    @DisplayName("Criterio 4: il comune di una OPT già registrata prima del selettore resta consultabile")
    class OptPreesistente {

        private UUID storica;
        private UUID recente;

        @BeforeEach
        void registraOptPreesistenti() {
            // Profili scritti direttamente nel database, come quelli creati prima dell'introduzione del selettore.
            storica = inserisciOpt("storica-279@picus.test", "OPT Storica", "OPT-279-STOR", "portici");
            recente = inserisciOpt("recente-279@picus.test", "OPT Recente", "OPT-279-REC", "063061");
        }

        @Test
        @DisplayName("Nell'elenco account del Banco compaiono i nomi dei comuni, sia con il codice storico sia con quello ISTAT")
        void elencoAccountConComuniLeggibili() throws Exception {
            assertThat(comuneNellElencoAccount(storica)).isEqualTo("Portici");
            assertThat(comuneNellElencoAccount(recente)).isEqualTo("Procida");
            // La dashboard completa usa la stessa mappa dei nomi del frammento aggiornato dopo le azioni.
            String dashboard = mvc.perform(get("/banco/dashboard").session(banco))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            assertThat(attributo(rigaAccount(dashboard, storica), "data-comune")).isEqualTo("Portici");
        }

        @Test
        @DisplayName("La OPT storica vede il proprio comune con il riferimento territoriale nella sua area")
        void areaOptConComuneEProvincia() throws Exception {
            MockHttpSession sessione = sessioneDopoAccesso("storica-279@picus.test");

            MvcResult esito = mvc.perform(get("/opt/dashboard").session(sessione))
                .andExpect(status().isOk())
                .andReturn();

            assertThat(esito.getModelAndView()).isNotNull();
            assertThat(esito.getModelAndView().getModel().get("comuneProfiloOpt"))
                .isEqualTo("Portici — Città metropolitana di Napoli (NA)");
        }

        @Test
        @DisplayName("Creare una nuova OPT con il selettore non modifica il comune dei profili esistenti")
        void nuovaCreazioneNonToccaIProfiliEsistenti() throws Exception {
            creaOpt(modulo("OPT-279-NUOVA", "OPT Nuova", "nuova-279@picus.test", "063059"));

            assertThat(comuneSalvato(storica)).isEqualTo("portici");
            assertThat(comuneSalvato(recente)).isEqualTo("063061");
            assertThat(conta("select count(*) from utenze_profili_opt where comune_codice = 'portici'")).isEqualTo(2);
        }
    }

    // modulo e chiamate HTTP

    /* Modulo valido con i nomi dei campi del form «Nuova organizzazione partner»; {@code comune} è il valore inviato. */
    private static Map<String, Object> modulo(String codiceStruttura, String nome, String email, String comune) {
        Map<String, Object> modulo = new LinkedHashMap<>();
        modulo.put("nome", nome);
        modulo.put("codiceStruttura", codiceStruttura);
        modulo.put("comune", comune);
        modulo.put("codiceFiscale", CF_NUMERICO);
        modulo.put("email", email);
        return modulo;
    }

    private ResultActions creaComeBanco(Map<String, Object> modulo) throws Exception {
        return mvc.perform(conCorpo(post("/api/opt"), modulo).session(banco).with(csrf()));
    }

    /** Crea la OPT, verifica il {@code 201} e restituisce l'identificativo dell'account. */
    private UUID creaOpt(Map<String, Object> modulo) throws Exception {
        String risposta = creaComeBanco(modulo)
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(risposta, "$.accountId"));
    }

    private MvcResult dashboardBanco() throws Exception {
        MvcResult esito = mvc.perform(get("/banco/dashboard").session(banco))
            .andExpect(status().isOk())
            .andReturn();
        assertThat(esito.getModelAndView()).isNotNull();
        return esito;
    }

    private List<ComuneSelezionabile> comuniDellaDashboard() throws Exception {
        return comuniDi(dashboardBanco());
    }

    @SuppressWarnings("unchecked")
    private static List<ComuneSelezionabile> comuniDi(MvcResult dashboard) {
        return (List<ComuneSelezionabile>) dashboard.getModelAndView().getModel().get("comuni");
    }

    private static String selectComuneNuovaOpt(MvcResult dashboard) throws Exception {
        String html = dashboard.getResponse().getContentAsString();
        Matcher select = Pattern.compile("<select id=\"nuova-opt-comune\".*?</select>", Pattern.DOTALL).matcher(html);
        assertThat(select.find()).as("select del comune nel modulo Nuova OPT").isTrue();
        return select.group();
    }

    /* Valore inviato e testo visibile di un'opzione del selettore. */
    private record OpzioneComune(String valore, String etichetta) {}

    /** Tutte le opzioni del {@code <select>}, nell'ordine del documento, con il testo già decodificato. */
    private static List<OpzioneComune> opzioniComune(String select) {
        Matcher opzione = Pattern.compile("<option\\b([^>]*)>([^<]*)</option>").matcher(select);
        List<OpzioneComune> opzioni = new ArrayList<>();
        while (opzione.find()) {
            Matcher valore = Pattern.compile("\\svalue=\"([^\"]*)\"").matcher(opzione.group(1));
            assertThat(valore.find()).as("attributo value in <option%s>", opzione.group(1)).isTrue();
            opzioni.add(new OpzioneComune(HtmlUtils.htmlUnescape(valore.group(1)),
                HtmlUtils.htmlUnescape(opzione.group(2).strip())));
        }
        assertThat(conteggio(select, "<option")).as("opzioni riconosciute nel select").isEqualTo(opzioni.size());
        return opzioni;
    }

    /**
     * Comune mostrato per l'account nel frammento aggiornato dell'elenco del Banco: la cella Comune e l'attributo
     * {@code data-comune} sono letti solo dentro l'{@code <article>} di quell'account.
     */
    private String comuneNellElencoAccount(UUID id) throws Exception {
        String frammento = mvc.perform(get("/banco/dashboard/account").session(banco))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        String riga = rigaAccount(frammento, id);
        String comune = attributo(riga, "data-comune");
        Matcher cella = Pattern.compile("<span class=\"cell-label\">Comune</span>\\s*<span>([^<]*)</span>")
            .matcher(riga);
        assertThat(cella.find()).as("cella Comune nella riga di %s", id).isTrue();
        assertThat(HtmlUtils.htmlUnescape(cella.group(1).strip())).as("cella Comune nella riga di %s", id)
            .isEqualTo(comune);
        assertThat(cella.find()).as("una sola cella Comune nella riga di %s", id).isFalse();
        return comune;
    }

    /** L'intero {@code <article>} dell'account, dall'apertura alla sua chiusura; deve comparire una sola volta. */
    private static String rigaAccount(String html, UUID id) {
        Matcher riga = Pattern.compile("<article class=\"account-row\"[^>]*\\sdata-id=\"" + id + "\"[^>]*>.*?</article>",
            Pattern.DOTALL).matcher(html);
        assertThat(riga.find()).as("riga dell'account %s nell'elenco", id).isTrue();
        String trovata = riga.group();
        assertThat(riga.find()).as("una sola riga per l'account %s", id).isFalse();
        assertThat(trovata.indexOf("<article", 1)).as("riga dell'account %s senza article annidati", id).isNegative();
        return trovata;
    }

    /** Attributo letto dal solo tag di apertura dell'elemento. */
    private static String attributo(String elemento, String nome) {
        String apertura = elemento.substring(0, elemento.indexOf('>') + 1);
        Matcher valore = Pattern.compile("\\s" + Pattern.quote(nome) + "=\"([^\"]*)\"").matcher(apertura);
        assertThat(valore.find()).as("attributo %s in %s", nome, apertura).isTrue();
        return HtmlUtils.htmlUnescape(valore.group(1));
    }

    private static int conteggio(String testo, String cercato) {
        return testo.split(Pattern.quote(cercato), -1).length - 1;
    }

    private void invitoSpeditoUnaVolta(String email, String nome) {
        verify(posta, times(1)).inviaLinkAttivazione(eq(email), eq(nome), anyString());
        String link = ultimoLink(posta, email, 1);
        assertThat(link).isNotBlank();
        assertThat(conta("""
                select count(*) from utenze_token_attivazione t join utenze_account a on a.id = t.account_id
                where a.email = ? and t.usato_il is null
                """, email)).isEqualTo(1);
    }

    private MvcResult accedi(String email, String password) throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("email", email);
        corpo.put("password", password);
        return mvc.perform(conCorpo(post("/api/auth/login"), corpo).with(csrf())).andReturn();
    }

    private MockHttpSession sessioneDopoAccesso(String email) throws Exception {
        MvcResult esito = accedi(email, PASSWORD_UTENTI);
        assertThat(esito.getResponse().getStatus()).as("accesso di %s", email).isEqualTo(204);
        MockHttpSession sessione = (MockHttpSession) esito.getRequest().getSession(false);
        assertThat(sessione).isNotNull();
        return sessione;
    }

    private static MockHttpServletRequestBuilder conCorpo(MockHttpServletRequestBuilder richiesta, Object corpo) {
        return richiesta.contentType(MediaType.APPLICATION_JSON).content(json(corpo));
    }

    // dati di partenza e letture su PostgreSQL

    /** Account Banco attivo con password nota; restituisce l'email. */
    private String inserisciBanco(String email) {
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, 'Banco di prova', 'BANCO', 'ATTIVO')
                """, UUID.randomUUID(), email, encoder.encode(PASSWORD_UTENTI));
        return email;
    }

    /** OPT attiva con profilo già salvato sul comune indicato; restituisce l'identificativo dell'account. */
    private UUID inserisciOpt(String email, String nome, String codiceStruttura, String comune) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, 'OPT', 'ATTIVO')
                """, id, email, encoder.encode(PASSWORD_UTENTI), nome);
        jdbc.update("""
                insert into utenze_profili_opt (account_id, codice_struttura, comune_codice, codice_fiscale)
                values (?, ?, ?, ?)
                """, id, codiceStruttura, comune, "80099999999");
        return id;
    }

    private String comuneSalvato(UUID account) {
        return jdbc.queryForObject("select comune_codice from utenze_profili_opt where account_id = ?",
            String.class, account);
    }

    private int conta(String sql, Object... parametri) {
        return jdbc.queryForObject(sql, Integer.class, parametri);
    }

    /* Righe salvate dalla registrazione di una OPT. */
    private record Conteggi(int account, int profiliOpt, int link) {}

    private Conteggi conteggi() {
        return new Conteggi(
            conta("select count(*) from utenze_account"),
            conta("select count(*) from utenze_profili_opt"),
            conta("select count(*) from utenze_token_attivazione"));
    }

    /* Il tentativo respinto non ha salvato account, profili o link e non ha spedito email. */
    private void nessunEffetto(Conteggi prima) {
        assertThat(conteggi()).as("account, profili OPT e link dopo il tentativo respinto").isEqualTo(prima);
        verify(posta, never()).inviaLinkAttivazione(anyString(), anyString(), anyString());
    }
}
