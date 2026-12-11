package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.attoparser.dom.Element;
import org.attoparser.dom.INode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;

/**
 * Test black box della #381 sui criteri di accettazione della User Story #378 "Aprire il menu dell'account con
 * profilo, tema, aiuto e uscita".
 *
 * Fonti. Gli esiti attesi vengono dai 7 criteri della #378 e dai 3 criteri di completamento della #381. Nei nomi dei
 * test CA-nn indica l'n-esimo criterio della #378: CA-01 cerchio con le iniziali in alto a destra e menu con le voci
 * del ruolo, con mouse, tastiera e touch; CA-02 Impostazioni del Banco con lo sblocco già previsto; CA-03 Profilo di
 * OPT e Operatore; CA-04 tema applicato subito e ritrovato a ogni accesso, anche da un altro dispositivo, Chiaro
 * senza scelta; CA-05 contrasti WCAG 2.2 AA con qualsiasi tema; CA-06 voci di Aiuto «In arrivo» senza collegamenti
 * finché i testi non sono disponibili; CA-07 Esci chiude la sessione e torna alla pagina di accesso. Dalla #381
 * vengono anche il rifiuto dei valori sconosciuti e il divieto di cambiare il tema di un altro account.
 *
 * Differenze rispetto al testo della #378. Il criterio 4 nomina un tema Chiaro: dopo la revisione di dicembre
 * (#445) Chiaro è l'aspetto predefinito e il tema predefinito è Pinguini alla Fragola, quindi senza scelta si attende
 * Pinguini alla Fragola con aspetto Chiaro. Il criterio 6 elenca tre voci «In arrivo»: con la #422 il manuale d'uso è
 * stato pubblicato, quindi si attende il manuale come collegamento funzionante e le due informative «In arrivo».
 *
 * Approccio. I test passano solo dalle rotte HTTP reali, con la catena di Spring Security attiva, il login JSON e il
 * token CSRF (SessioneDiProva). Il sistema si osserva come lo vede l'utente: pagine HTML rese, risposte dell'API e
 * foglio di stile servito. Il database si usa soltanto per preparare gli account (DatiSintetici). La password delle
 * impostazioni del Banco è configurata come nei test dello sblocco, con la stessa proprietà, così Spring riusa quel
 * contesto e lo sblocco previsto dal criterio 2 è attivo. Le parti che
 * dipendono dal browser (applicazione immediata del tema, comportamento del popover, ritorno alla pagina di accesso
 * dopo Esci) sono verificate dai test JavaScript menu-account-collaudo.test.mjs e menu-account.test.mjs.
 *
 * Tecniche. Classi di equivalenza su ruolo (Banco, OPT, Operatore, anonimo), su tema e aspetto (valori dell'elenco,
 * valori sconosciuti) e sullo stato della sessione (aperta, chiusa, seconda sessione); test negativi sempre
 * affiancati dal caso positivo.
 *
 * Esecuzione: tag blackbox, US-378 e task-381; richiede Docker attivo per PostgreSQL 17.
 */
@IntegrazionePostgresql
@TestPropertySource(properties =
    "picus.utenze.impostazioni-banco.password=" + SbloccoImpostazioniIntegrazioneTest.PASSWORD)
@Tag("blackbox")
@Tag("US-378")
@Tag("task-381")
@DisplayName("#381 Black box: menu dell'account, tema e uscita (US #378)")
class MenuAccountBlackBoxTest {

    private static final String API_TEMA = "/api/account/tema";
    private static final String LOGOUT = "/api/auth/logout";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private AccessoDiProva accesso;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
    }

    @AfterEach
    void ripristina() {
        dati.svuota();
    }

    // CA-01: cerchio e menu del ruolo

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("CA-01 Ogni ruolo trova in testata il cerchio con le sue iniziali che apre il menu con le voci"
        + " previste")
    void menuDelRuolo(RuoloUtente ruolo) throws Exception {
        SessioneDiProva sessione = accesso.accedi(account(ruolo));

        DocumentoHtml pagina = pagina(sessione, dashboard(ruolo));

        Element cerchio = pagina.tutti("button").stream()
            .filter(b -> "menu-account".equals(b.getAttributeValue("popovertarget"))).findFirst().orElseThrow();
        assertThat(DocumentoHtml.testo(cerchio)).isEqualTo(iniziali(ruolo));
        Element testata = pagina.conClasse("testata-azioni").getFirst();
        assertThat(DocumentoHtml.dentro(testata, "button")).contains(cerchio);
        assertThat(vociDelMenu(pagina)).containsExactly(vocePersonale(ruolo), "Tema", "Aspetto", "Aiuto", "Esci");
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("CA-01 Con mouse, tastiera e touch: comandi nativi, pannello che il browser apre, chiude con Esc e da"
        + " cui riporta il focus")
    void usabileConOgniDispositivoDiPuntamento(RuoloUtente ruolo) throws Exception {
        DocumentoHtml pagina = pagina(accesso.accedi(account(ruolo)), dashboard(ruolo));

        Element pannello = pannello(pagina);
        assertThat(pannello.hasAttribute("popover")).isTrue();
        assertThat(pannello.getAttributeValue("role")).isEqualTo("dialog");
        List<Element> comandi = new ArrayList<>();
        for (Element e : interni(pannello)) {
            if (e.hasAttribute("data-sezione") || e.hasAttribute("data-esci") || e.hasAttribute("data-scelta")
                || "summary".equals(e.getElementName())) {
                comandi.add(e);
            }
        }
        assertThat(comandi).extracting(Element::getElementName).containsOnly("a", "button", "input", "summary");
        assertThat(interni(pannello)).noneMatch(e -> e.hasAttribute("tabindex")
            && Integer.parseInt(e.getAttributeValue("tabindex")) < 0);
        assertThat(pagina.tutti("meta")).anySatisfy(meta -> {
            assertThat(meta.getAttributeValue("name")).isEqualTo("viewport");
            assertThat(meta.getAttributeValue("content")).contains("width=device-width");
        });
    }

    @Test
    @DisplayName("CA-01 Senza accesso non c'è menu: la pagina riservata rimanda all'accesso e l'API risponde 401")
    void senzaAccesso() throws Exception {
        mvc.perform(get("/banco/dashboard").accept(MediaType.TEXT_HTML)).andExpect(status().is3xxRedirection());
        mvc.perform(get(API_TEMA).accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
        mvc.perform(get("/login").accept(MediaType.TEXT_HTML)).andExpect(status().isOk())
            .andExpect(content().string(not(containsString("id=\"menu-account\""))));
    }

    // CA-02 e CA-03: voce personale

    @Test
    @DisplayName("CA-02 Il Banco apre Impostazioni nella sua dashboard e le trova bloccate dallo sblocco già previsto")
    void impostazioniDelBanco() throws Exception {
        SessioneDiProva banco = accesso.accedi(dati.banco("Banco Napoli"));
        DocumentoHtml pagina = pagina(banco, "/banco/dashboard");

        assertThat(hrefVocePersonale(pagina)).isEqualTo("/banco/dashboard#impostazioni");
        assertThat(pagina.id()).contains("impostazioni");
        banco.get("/api/impostazioni/sblocco").andExpect(status().isOk())
            .andExpect(jsonPath("$.protezioneAttiva").value(true))
            .andExpect(jsonPath("$.sbloccate").value(false));
        banco.get("/api/monitoraggio/configurazione-opt").andExpect(status().isForbidden())
            .andExpect(jsonPath("$.codice").value("IMPOSTAZIONI_BLOCCATE"));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "OPT,       /opt/dashboard#profilo,         profilo",
        "OPERATORE, /operatore/dashboard#sicurezza, sicurezza"
    })
    @DisplayName("CA-03 OPT e Operatore aprono Profilo nella propria dashboard, senza la voce Impostazioni")
    void profilo(RuoloUtente ruolo, String indirizzo, String sezione) throws Exception {
        DocumentoHtml pagina = pagina(accesso.accedi(account(ruolo)), dashboard(ruolo));

        assertThat(hrefVocePersonale(pagina)).isEqualTo(indirizzo);
        assertThat(pagina.id()).contains(sezione);
        assertThat(vociDelMenu(pagina)).doesNotContain("Impostazioni");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"OPT", "OPERATORE"})
    @DisplayName("CA-02 Le impostazioni del Banco restano chiuse a OPT e Operatore anche aprendo l'indirizzo a mano")
    void impostazioniNegateAgliAltri(RuoloUtente ruolo) throws Exception {
        SessioneDiProva sessione = accesso.accedi(account(ruolo));

        int pagina = sessione.get("/banco/dashboard").andReturn().getResponse().getStatus();
        assertThat(pagina).isIn(302, 403, 404);
        sessione.get("/api/monitoraggio/configurazione-opt").andExpect(status().isForbidden());
    }

    // CA-04: tema

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("CA-04 Senza una scelta valgono il tema predefinito e l'aspetto Chiaro")
    void predefinito(RuoloUtente ruolo) throws Exception {
        SessioneDiProva sessione = accesso.accedi(account(ruolo));

        sessione.get(API_TEMA).andExpect(status().isOk())
            .andExpect(jsonPath("$.tema").value(TemaInterfaccia.PREDEFINITO.name()))
            .andExpect(jsonPath("$.aspetto").value("CHIARO"));
        sessione.get(dashboard(ruolo))
            .andExpect(content().string(containsString("data-tema=\"PINGUINI_ALLA_FRAGOLA\"")))
            .andExpect(content().string(containsString("data-aspetto=\"CHIARO\"")));
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
        "PINGUINI_ALLA_FRAGOLA, SCURO",
        "PINGUINI_ALLA_FRAGOLA, AUTOMATICO",
        "BANCO_ALIMENTARE,      CHIARO",
        "BANCO_ALIMENTARE,      SCURO",
        "BANCO_ALIMENTARE,      AUTOMATICO"
    })
    @DisplayName("CA-04 La scelta vale subito nella pagina successiva e si ritrova a un nuovo accesso da un altro"
        + " dispositivo")
    void sceltaRitrovata(String tema, String aspetto) throws Exception {
        UUID account = dati.opt("OPT Aurora", "napoli");
        SessioneDiProva telefono = accesso.accedi(account);

        telefono.put(API_TEMA, coppia(tema, aspetto)).andExpect(status().isOk())
            .andExpect(jsonPath("$.tema").value(tema)).andExpect(jsonPath("$.aspetto").value(aspetto));
        telefono.get("/opt/dashboard")
            .andExpect(content().string(containsString("data-tema=\"" + tema + "\"")))
            .andExpect(content().string(containsString("data-aspetto=\"" + aspetto + "\"")));

        SessioneDiProva computer = accesso.accedi(account);
        computer.get(API_TEMA).andExpect(jsonPath("$.tema").value(tema))
            .andExpect(jsonPath("$.aspetto").value(aspetto));
        computer.get("/opt/dashboard")
            .andExpect(content().string(containsString("data-tema=\"" + tema + "\"")))
            .andExpect(content().string(containsString("data-aspetto=\"" + aspetto + "\"")));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "{\"tema\": \"VERDE\", \"aspetto\": \"SCURO\"}",
        "{\"tema\": \"BANCO_ALIMENTARE\", \"aspetto\": \"NOTTE\"}",
        "{\"tema\": \"banco_alimentare\", \"aspetto\": \"scuro\"}",
        "{\"tema\": \"CHIARO\", \"aspetto\": \"BANCO_ALIMENTARE\"}",
        "{\"tema\": \"\", \"aspetto\": \"\"}",
        "{\"tema\": \"BANCO_ALIMENTARE\"}",
        "{\"tema\": \"<script>\", \"aspetto\": \"SCURO\"}"})
    @DisplayName("CA-04 Un valore sconosciuto è rifiutato con 400 e la scelta precedente resta intera")
    void valoreSconosciuto(String corpo) throws Exception {
        SessioneDiProva sessione = accesso.accedi(dati.banco("Banco Napoli"));
        sessione.put(API_TEMA, coppia("BANCO_ALIMENTARE", "AUTOMATICO")).andExpect(status().isOk());

        sessione.put(API_TEMA, corpo).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.messaggio").isNotEmpty());

        sessione.get(API_TEMA).andExpect(jsonPath("$.tema").value("BANCO_ALIMENTARE"))
            .andExpect(jsonPath("$.aspetto").value("AUTOMATICO"));
        sessione.get("/banco/dashboard").andExpect(content().string(containsString("data-aspetto=\"AUTOMATICO\"")));
    }

    @Test
    @DisplayName("CA-04 Nessun utente cambia il tema di un altro: ognuno legge e salva solo il proprio")
    void nessunoCambiaIlTemaAltrui() throws Exception {
        UUID banco = dati.banco("Banco Napoli");
        UUID opt = dati.opt("OPT Aurora", "napoli");
        SessioneDiProva sessioneBanco = accesso.accedi(banco);
        SessioneDiProva sessioneOpt = accesso.accedi(opt);

        String conCampoAccount =
            "{\"tema\": \"BANCO_ALIMENTARE\", \"aspetto\": \"SCURO\", \"account\": \"" + banco + "\"}";
        sessioneOpt.put(API_TEMA, conCampoAccount)
            .andExpect(status().isBadRequest());
        int conAccount = sessioneOpt.put(API_TEMA + "/" + banco, coppia("BANCO_ALIMENTARE", "SCURO"))
            .andReturn().getResponse().getStatus();
        sessioneOpt.put(API_TEMA, coppia("BANCO_ALIMENTARE", "SCURO")).andExpect(status().isOk());

        assertThat(conAccount).isNotEqualTo(200);
        sessioneBanco.get(API_TEMA).andExpect(jsonPath("$.tema").value("PINGUINI_ALLA_FRAGOLA"))
            .andExpect(jsonPath("$.aspetto").value("CHIARO"));
        sessioneOpt.get(API_TEMA).andExpect(jsonPath("$.tema").value("BANCO_ALIMENTARE"));
    }

    @Test
    @DisplayName("CA-04 Senza accesso o senza token CSRF il tema non cambia")
    void modificaNonAutorizzata() throws Exception {
        UUID banco = dati.banco("Banco Napoli");
        SessioneDiProva anonima = SessioneDiProva.anonima(mvc);

        anonima.put(API_TEMA, coppia("BANCO_ALIMENTARE", "SCURO")).andExpect(status().isUnauthorized());
        int senzaCsrf = mvc.perform(put(API_TEMA)
                .contentType(MediaType.APPLICATION_JSON).content(coppia("BANCO_ALIMENTARE", "SCURO")))
            .andReturn().getResponse().getStatus();

        assertThat(senzaCsrf).isIn(401, 403);
        accesso.accedi(banco).get(API_TEMA).andExpect(jsonPath("$.tema").value("PINGUINI_ALLA_FRAGOLA"));
    }

    // CA-05: contrasti

    @ParameterizedTest(name = "{0}")
    @EnumSource(TemaInterfaccia.class)
    @DisplayName("CA-05 Con ogni tema, in chiaro e in scuro, il foglio servito rispetta i contrasti AA del menu e"
        + " delle pagine")
    void contrasti(TemaInterfaccia tema) throws Exception {
        SessioneDiProva sessione = accesso.accedi(dati.banco("Banco Napoli"));
        String html = sessione.get("/banco/dashboard").andReturn().getResponse().getContentAsString();
        assertThat(html).contains("/css/picus.css").contains("/css/scrivania.css");
        FoglioDiStile foglio = FoglioDiStile.di(mvc.perform(get("/css/picus.css")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());

        for (boolean scuro : new boolean[] {false, true}) {
            String aspetto = scuro ? "scuro" : "chiaro";
            String raised = foglio.colore(tema, scuro, "color-raised");
            assertAA(foglio.colore(tema, scuro, "color-deep"), raised, 4.5, tema, aspetto, "voci del menu");
            assertAA(foglio.colore(tema, scuro, "color-slate-600"), raised, 4.5, tema, aspetto, "ruolo e legende");
            assertAA(foglio.colore(tema, scuro, "color-slate-700"), foglio.colore(tema, scuro, "color-slate-100"), 4.5,
                tema, aspetto, "aspetti non scelti");
            assertAA(foglio.colore(tema, scuro, "color-warning"), foglio.colore(tema, scuro, "color-warning-bg"), 4.5,
                tema, aspetto, "In arrivo");
            assertAA(foglio.colore(tema, scuro, "color-paper"), foglio.colore(tema, scuro, "color-primary"), 4.5,
                tema, aspetto, "iniziali nel cerchio");
            assertAA(foglio.colore(tema, scuro, "color-deep"), foglio.colore(tema, scuro, "color-ground"), 4.5,
                tema, aspetto, "testo delle pagine");
            assertAA(foglio.colore(tema, scuro, "color-focus"), raised, 3.0, tema, aspetto, "focus");
        }
    }

    // CA-06: Aiuto

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("CA-06 Aiuto: le informative sono «In arrivo» senza collegamento e non si aprono; il manuale"
        + " pubblicato sì")
    void aiuto(RuoloUtente ruolo) throws Exception {
        SessioneDiProva sessione = accesso.accedi(account(ruolo));
        DocumentoHtml pagina = pagina(sessione, dashboard(ruolo));

        Element aiuto = pagina.conClasse("menu-account-aiuto").getFirst();
        List<Element> righe = DocumentoHtml.dentro(aiuto, "li");
        assertThat(righe).extracting(DocumentoHtml::testo)
            .containsExactly("Manuale d’uso", "Cookie policy In arrivo", "Privacy policy In arrivo");
        assertThat(DocumentoHtml.dentro(righe.get(1), "a")).isEmpty();
        assertThat(DocumentoHtml.dentro(righe.get(2), "a")).isEmpty();
        String manuale = DocumentoHtml.dentro(righe.get(0), "a").getFirst().getAttributeValue("href");

        sessione.get(manuale).andExpect(status().isOk());
        sessione.get("/aiuto/cookie-policy").andExpect(status().isNotFound());
        sessione.get("/aiuto/privacy-policy").andExpect(status().isNotFound());
    }

    // CA-07: Esci

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("CA-07 Esci chiude la sessione: le pagine riportano all'accesso, che conferma l'uscita")
    void esci(RuoloUtente ruolo) throws Exception {
        SessioneDiProva sessione = accesso.accedi(account(ruolo));
        sessione.get(dashboard(ruolo)).andExpect(status().isOk());

        sessione.post(LOGOUT, null).andExpect(status().isNoContent());

        String destinazione = sessione.get(dashboard(ruolo)).andExpect(status().is3xxRedirection())
            .andReturn().getResponse().getRedirectedUrl();
        assertThat(destinazione).contains("/login");
        sessione.get(API_TEMA).andExpect(status().isUnauthorized());
        mvc.perform(get("/login").param("logout", "").accept(MediaType.TEXT_HTML)).andExpect(status().isOk())
            .andExpect(content().string(containsString("Disconnessione completata.")));
    }

    @Test
    @DisplayName("CA-07 Dopo l'uscita si può accedere di nuovo e si ritrova il proprio tema")
    void nuovoAccessoDopoLUscita() throws Exception {
        UUID account = dati.banco("Banco Napoli");
        SessioneDiProva prima = accesso.accedi(account);
        prima.put(API_TEMA, coppia("BANCO_ALIMENTARE", "SCURO")).andExpect(status().isOk());
        prima.post(LOGOUT, null).andExpect(status().isNoContent());

        accesso.accedi(account).get("/banco/dashboard").andExpect(status().isOk())
            .andExpect(content().string(containsString("data-tema=\"BANCO_ALIMENTARE\"")));
    }

    // supporto

    private UUID account(RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> dati.banco("Banco Napoli");
            case OPT -> dati.opt("OPT Aurora", "napoli");
            case OPERATORE -> dati.operatore("Mario Bianchi", "INTERNO_BANCO", "napoli", false, dati.misura("M01"));
        };
    }

    private static String iniziali(RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> "BN";
            case OPT -> "OA";
            case OPERATORE -> "MB";
        };
    }

    private static String vocePersonale(RuoloUtente ruolo) {
        return ruolo == RuoloUtente.BANCO ? "Impostazioni" : "Profilo";
    }

    private static String dashboard(RuoloUtente ruolo) {
        return "/" + ruolo.name().toLowerCase(Locale.ROOT) + "/dashboard";
    }

    private static String coppia(String tema, String aspetto) {
        return "{\"tema\": \"" + tema + "\", \"aspetto\": \"" + aspetto + "\"}";
    }

    private static DocumentoHtml pagina(SessioneDiProva sessione, String percorso) throws Exception {
        return DocumentoHtml.di(sessione.get(percorso).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
    }

    private static Element pannello(DocumentoHtml pagina) {
        return pagina.tutti("div").stream().filter(d -> "menu-account".equals(d.getAttributeValue("id")))
            .findFirst().orElseThrow();
    }

    /** Voce personale, legende di Tema e Aspetto, Aiuto ed Esci, nell'ordine in cui compaiono nel menu. */
    private static List<String> vociDelMenu(DocumentoHtml pagina) {
        return interni(pannello(pagina)).stream()
            .filter(e -> e.hasAttribute("data-sezione") || "legend".equals(e.getElementName())
                || "summary".equals(e.getElementName()) || e.hasAttribute("data-esci"))
            .map(DocumentoHtml::testo)
            .toList();
    }

    private static String hrefVocePersonale(DocumentoHtml pagina) {
        return interni(pannello(pagina)).stream().filter(e -> e.hasAttribute("data-sezione")).findFirst()
            .orElseThrow().getAttributeValue("href");
    }

    private static List<Element> interni(Element radice) {
        List<Element> trovati = new ArrayList<>();
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof Element elemento) {
                trovati.add(elemento);
                trovati.addAll(interni(elemento));
            }
        }
        return trovati;
    }

    private static void assertAA(String primoPiano, String sfondo, double soglia, TemaInterfaccia tema, String aspetto,
                                 String dove) {
        assertThat(FoglioDiStile.contrasto(primoPiano, sfondo))
            .as("%s con %s %s (%s su %s)", dove, tema, aspetto, primoPiano, sfondo)
            .isGreaterThanOrEqualTo(soglia);
    }
}
