package it.unina.picus.utenze.web;

import static it.unina.picus.utenze.web.MenuAccountDiProva.coppia;
import static it.unina.picus.utenze.web.MenuAccountDiProva.dashboard;
import static it.unina.picus.utenze.web.MenuAccountDiProva.scelta;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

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
 * il login JSON e PostgreSQL 17 (story #378, criteri 1, 4 e 7; criteri di completamento 2 e 3 della #381).
 *
 * Qui stanno solo i casi che MenuAccountBlackBoxTest non copre: più sessioni aperte insieme, il menu nelle pagine di
 * un altro modulo, le risposte JSON senza menu e un account revocato a sessione aperta. Due login dello stesso
 * account rappresentano due dispositivi, due account diversi rappresentano due utenti. Il database si usa per
 * preparare gli account e per osservare la scelta salvata. La pagina di errore con il tema dell'account non si può
 * osservare con MockMvc, che non inoltra a /error: la coprono il test di unità dell'intercettore e, su Tomcat, i test
 * delle pagine di errore già presenti.
 */
@IntegrazionePostgresql
@Tag("task-381")
@DisplayName("#381 Menu dell'account, tema e uscita: integrazione su HTTP e PostgreSQL")
class MenuAccountIntegrazioneTest {

    private static final String API = "/api/account/tema";
    private static final String LOGOUT = "/api/auth/logout";
    private static final String BANCO_SCURO = coppia("BANCO_ALIMENTARE", "SCURO");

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
        UUID account = MenuAccountDiProva.account(dati, ruolo);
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
        computer.put(API, coppia("PINGUINI_ALLA_FRAGOLA", "AUTOMATICO")).andExpect(status().isOk());

        telefono.get(API).andExpect(jsonPath("$.tema").value("PINGUINI_ALLA_FRAGOLA"))
            .andExpect(jsonPath("$.aspetto").value("AUTOMATICO"));
        assertThat(scelta(jdbc, account)).containsExactly("PINGUINI_ALLA_FRAGOLA", "AUTOMATICO");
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
        assertThat(scelta(jdbc, opt)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
        assertThat(scelta(jdbc, banco)).containsExactly("BANCO_ALIMENTARE", "SCURO");
    }

    @Test
    @DisplayName("Con l'account di un altro nella query la scelta si salva per l'account della sessione")
    void accountNellaQueryIgnorato() throws Exception {
        UUID vittima = dati.banco("Banco Napoli");
        UUID richiedente = dati.opt("OPT Aurora", "napoli");
        SessioneDiProva sessione = accesso.accedi(richiedente);

        sessione.put(API + "?account=" + vittima, BANCO_SCURO).andExpect(status().isOk());

        assertThat(scelta(jdbc, richiedente)).containsExactly("BANCO_ALIMENTARE", "SCURO");
        assertThat(scelta(jdbc, vittima)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
    }

    // Menu nelle pagine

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

    // Uscita e revoca

    @Test
    @DisplayName("Uscire da un dispositivo chiude quella sessione, non quella aperta sull'altro dispositivo")
    void escoSoloDaQuestoDispositivo() throws Exception {
        UUID account = dati.opt("OPT Aurora", "napoli");
        SessioneDiProva telefono = accesso.accedi(account);
        SessioneDiProva computer = accesso.accedi(account);

        telefono.post(LOGOUT, null).andExpect(status().isNoContent());

        telefono.get(API).andExpect(status().isUnauthorized());
        telefono.put(API, BANCO_SCURO).andExpect(status().isUnauthorized());
        computer.get(API).andExpect(status().isOk());
        computer.get("/opt/dashboard").andExpect(status().isOk());
        assertThat(scelta(jdbc, account)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
    }

    @Test
    @DisplayName("Un account revocato mentre è collegato non legge né cambia più il tema: 401")
    void accountRevocato() throws Exception {
        UUID account = dati.opt("OPT Aurora", "napoli");
        SessioneDiProva sessione = accesso.accedi(account);

        dati.impostaStatoAccount(account, "REVOCATO");

        sessione.get(API).andExpect(status().isUnauthorized());
        sessione.put(API, BANCO_SCURO).andExpect(status().isUnauthorized());
        assertThat(scelta(jdbc, account)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
    }
}
