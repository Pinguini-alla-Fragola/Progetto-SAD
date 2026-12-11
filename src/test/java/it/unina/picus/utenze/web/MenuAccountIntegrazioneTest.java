package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.attoparser.dom.Element;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di integrazione della #381 sul menu dell'account, sul tema e sull'uscita con la catena di sicurezza reale,
 * il login JSON e PostgreSQL 17 (story #378, criteri 1, 4 e 7; criteri di completamento 1, 2 e 3 della #381).
 *
 * Rispetto ai test di tema e aspetto già presenti, che verificano l'API su una sola sessione, qui si lavora con più
 * sessioni aperte insieme: due login dello stesso account rappresentano due dispositivi, due account diversi
 * rappresentano due utenti. Si verificano il tema che segue l'account e non la sessione, il menu anche nelle pagine
 * di un altro modulo, l'isolamento fra account e la chiusura della sola sessione da cui si esce. Il database si usa
 * per preparare gli account e per osservare la scelta salvata. La pagina di errore con il tema dell'account non si
 * può osservare con MockMvc, che non inoltra a /error: la coprono il test di unità dell'intercettore e, su Tomcat,
 * i test delle pagine di errore già presenti.
 */
@IntegrazionePostgresql
@Tag("task-381")
@DisplayName("#381 Menu dell'account, tema e uscita: integrazione su HTTP e PostgreSQL")
class MenuAccountIntegrazioneTest {

    private static final String API = "/api/account/tema";
    private static final String LOGOUT = "/api/auth/logout";
    private static final String BANCO_SCURO = "{\"tema\": \"BANCO_ALIMENTARE\", \"aspetto\": \"SCURO\"}";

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

    // Tema su più dispositivi

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("Il tema scelto su un dispositivo vale anche sull'altro, già collegato, al caricamento successivo")
    void dueDispositiviAperti(RuoloUtente ruolo) throws Exception {
        UUID account = account(ruolo);
        SessioneDiProva telefono = accesso.accedi(account);
        SessioneDiProva computer = accesso.accedi(account);
        computer.get(dashboard(ruolo))
            .andExpect(content().string(containsString("data-tema=\"PINGUINI_ALLA_FRAGOLA\"")));

        telefono.put(API, BANCO_SCURO).andExpect(status().isOk());

        computer.get(dashboard(ruolo)).andExpect(status().isOk())
            .andExpect(content().string(containsString("data-tema=\"BANCO_ALIMENTARE\"")))
            .andExpect(content().string(containsString("data-aspetto=\"SCURO\"")));
        computer.get(API).andExpect(jsonPath("$.tema").value("BANCO_ALIMENTARE"))
            .andExpect(jsonPath("$.aspetto").value("SCURO"));
    }

    @Test
    @DisplayName("L'ultimo cambio vince, da qualsiasi dispositivo arrivi")
    void ultimoCambioVince() throws Exception {
        UUID account = dati.opt("OPT Aurora", "napoli");
        SessioneDiProva telefono = accesso.accedi(account);
        SessioneDiProva computer = accesso.accedi(account);

        telefono.put(API, BANCO_SCURO).andExpect(status().isOk());
        computer.put(API, "{\"tema\": \"PINGUINI_ALLA_FRAGOLA\", \"aspetto\": \"AUTOMATICO\"}")
            .andExpect(status().isOk());

        telefono.get(API).andExpect(jsonPath("$.tema").value("PINGUINI_ALLA_FRAGOLA"))
            .andExpect(jsonPath("$.aspetto").value("AUTOMATICO"));
        assertThat(scelta(account)).containsExactly("PINGUINI_ALLA_FRAGOLA", "AUTOMATICO");
    }

    @Test
    @DisplayName("Il tema resta dopo l'uscita e il nuovo accesso")
    void restaDopoUnNuovoAccesso() throws Exception {
        UUID account = dati.operatore("Mario Bianchi", "INTERNO_BANCO", "napoli", false);
        SessioneDiProva prima = accesso.accedi(account);
        prima.put(API, "{\"tema\": \"BANCO_ALIMENTARE\", \"aspetto\": \"AUTOMATICO\"}").andExpect(status().isOk());
        prima.post(LOGOUT, null).andExpect(status().isNoContent());

        SessioneDiProva dopo = accesso.accedi(account);

        dopo.get(API).andExpect(jsonPath("$.tema").value("BANCO_ALIMENTARE"))
            .andExpect(jsonPath("$.aspetto").value("AUTOMATICO"));
        dopo.get("/operatore/dashboard").andExpect(content().string(containsString("data-aspetto=\"AUTOMATICO\"")));
    }

    // Isolamento fra account

    @Test
    @DisplayName("Con due account collegati insieme, il tema di uno non cambia le pagine dell'altro")
    void dueAccountInsieme() throws Exception {
        UUID banco = dati.banco("Banco Napoli");
        UUID opt = dati.opt("OPT Aurora", "napoli");
        SessioneDiProva sessioneBanco = accesso.accedi(banco);
        SessioneDiProva sessioneOpt = accesso.accedi(opt);

        sessioneBanco.put(API, BANCO_SCURO).andExpect(status().isOk());

        sessioneOpt.get("/opt/dashboard")
            .andExpect(content().string(containsString("data-tema=\"PINGUINI_ALLA_FRAGOLA\"")))
            .andExpect(content().string(containsString("data-aspetto=\"CHIARO\"")));
        sessioneOpt.get(API).andExpect(jsonPath("$.tema").value("PINGUINI_ALLA_FRAGOLA"));
        assertThat(scelta(opt)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
    }

    @Test
    @DisplayName("Un altro account non può cambiare il tema altrui neppure indicandolo nel percorso o nella query")
    void nessunAccountNelPercorso() throws Exception {
        UUID vittima = dati.banco("Banco Napoli");
        SessioneDiProva altro = accesso.accedi(dati.opt("OPT Aurora", "napoli"));

        int conId = altro.put(API + "/" + vittima, BANCO_SCURO).andReturn().getResponse().getStatus();
        altro.put(API + "?account=" + vittima, BANCO_SCURO).andExpect(status().isOk());

        assertThat(conId).isIn(403, 404, 405);
        assertThat(scelta(vittima)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
    }

    // Menu nelle pagine

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("La dashboard di ogni ruolo ha il cerchio con le iniziali e il menu con nome, ruolo e voce personale")
    void menuNellaDashboard(RuoloUtente ruolo) throws Exception {
        SessioneDiProva sessione = accesso.accedi(account(ruolo));

        DocumentoHtml pagina = pagina(sessione, dashboard(ruolo));

        assertThat(pagina.conClasse("account-cerchio")).isNotEmpty();
        Element chi = pagina.conClasse("menu-account-chi").getFirst();
        assertThat(DocumentoHtml.testo(chi)).contains(nome(ruolo)).endsWith(nomeRuolo(ruolo));
        assertThat(pagina.tutti("a").stream().filter(a -> a.hasAttribute("data-sezione")).toList())
            .singleElement()
            .satisfies(voce -> assertThat(voce.getAttributeValue("href"))
                .isEqualTo(TestataAccount.SezioneAccount.di(ruolo).indirizzo()));
    }

    @Test
    @DisplayName("Anche le pagine di un altro modulo, come la nuova richiesta dell'OPT, hanno menu e tema scelti")
    void menuInUnAltroModulo() throws Exception {
        SessioneDiProva sessione = accesso.accedi(dati.opt("OPT Aurora", "napoli"));
        sessione.put(API, BANCO_SCURO).andExpect(status().isOk());

        sessione.get("/richieste/nuova").andExpect(status().isOk())
            .andExpect(content().string(containsString("data-tema=\"BANCO_ALIMENTARE\"")))
            .andExpect(content().string(containsString("id=\"menu-account\"")));
    }

    @Test
    @DisplayName("Un'API non riceve il menu: il corpo resta JSON")
    void apiSenzaMenu() throws Exception {
        SessioneDiProva sessione = accesso.accedi(dati.banco("Banco Napoli"));

        sessione.get(API).andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(content().string(not(containsString("menu-account"))));
    }

    // Uscita

    @Test
    @DisplayName("Dopo l'uscita la sessione non legge né cambia il tema e le pagine riportano all'accesso")
    void dopoLUscita() throws Exception {
        UUID account = dati.banco("Banco Napoli");
        SessioneDiProva sessione = accesso.accedi(account);

        sessione.post(LOGOUT, null).andExpect(status().isNoContent());

        sessione.get(API).andExpect(status().isUnauthorized());
        int modifica = sessione.put(API, BANCO_SCURO).andReturn().getResponse().getStatus();
        assertThat(modifica).isIn(401, 403);
        assertThat(scelta(account)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
        sessione.get("/banco/dashboard").andExpect(status().is3xxRedirection());
    }

    @Test
    @DisplayName("Uscire da un dispositivo chiude quella sessione, non quella aperta sull'altro dispositivo")
    void escoSoloDaQuestoDispositivo() throws Exception {
        UUID account = dati.opt("OPT Aurora", "napoli");
        SessioneDiProva telefono = accesso.accedi(account);
        SessioneDiProva computer = accesso.accedi(account);

        telefono.post(LOGOUT, null).andExpect(status().isNoContent());

        telefono.get(API).andExpect(status().isUnauthorized());
        computer.get(API).andExpect(status().isOk());
        computer.get("/opt/dashboard").andExpect(status().isOk());
    }

    @Test
    @DisplayName("Un account revocato mentre è collegato non legge più il tema")
    void accountRevocato() throws Exception {
        UUID account = dati.opt("OPT Aurora", "napoli");
        SessioneDiProva sessione = accesso.accedi(account);

        dati.impostaStatoAccount(account, "REVOCATO");

        sessione.get(API).andExpect(status().isUnauthorized());
        assertThat(sessione.put(API, BANCO_SCURO).andReturn().getResponse().getStatus()).isIn(401, 403);
        assertThat(scelta(account)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
    }

    // supporto

    private UUID account(RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> dati.banco(nome(ruolo));
            case OPT -> dati.opt(nome(ruolo), "napoli");
            case OPERATORE -> dati.operatore(nome(ruolo), "INTERNO_BANCO", "napoli", false, dati.misura("M01"));
        };
    }

    private static String nome(RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> "Banco Napoli";
            case OPT -> "OPT Aurora";
            case OPERATORE -> "Mario Bianchi";
        };
    }

    private static String nomeRuolo(RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> "Banco";
            case OPT -> "Organizzazione partner";
            case OPERATORE -> "Operatore";
        };
    }

    private static String dashboard(RuoloUtente ruolo) {
        return "/" + ruolo.name().toLowerCase(Locale.ROOT) + "/dashboard";
    }

    private static DocumentoHtml pagina(SessioneDiProva sessione, String percorso) throws Exception {
        return DocumentoHtml.di(sessione.get(percorso).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
    }

    private List<String> scelta(UUID account) {
        return jdbc.queryForObject("select tema, aspetto from utenze_account where id = ?",
            (riga, n) -> List.of(riga.getString("tema"), riga.getString("aspetto")), account);
    }
}
