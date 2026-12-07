package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/** Referente dal profilo dell'OPT (#402), con la catena di sicurezza e PostgreSQL reali. */
@IntegrazionePostgresql
@DisplayName("Referente dell'OPT su PostgreSQL (#402)")
class ReferenteOptPostgresTest {

    private static final String URL = "/api/opt/profilo/referente";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private LimitatoreAccessi limitatore;

    private AccountConAccesso account;
    private String emailOpt;
    private UUID opt;
    private MockHttpSession sessioneOpt;

    @BeforeEach
    void prepara() throws Exception {
        new DatiSintetici(jdbc).svuota();
        limitatore.azzeraTutto();
        account = new AccountConAccesso(jdbc, mvc, encoder);
        emailOpt = AccountConAccesso.email("referente");
        opt = account.opt(emailOpt);
        sessioneOpt = account.accedi(emailOpt);
    }

    @Test
    @DisplayName("Senza referente la scheda lo dice; il nuovo, ripulito, si rilegge al nuovo accesso con la stessa utenza")
    void salvaERilegge() throws Exception {
        leggi(sessioneOpt).andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value(nullValue()))
                .andExpect(jsonPath("$.cognome").value(nullValue()));

        salva(sessioneOpt, "{\"nome\":\"  Maria   Grazia \",\"cognome\":\"D'Angelo\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Maria Grazia"))
                .andExpect(jsonPath("$.cognome").value("D'Angelo"));

        leggi(account.accedi(emailOpt)).andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Maria Grazia"))
                .andExpect(jsonPath("$.cognome").value("D'Angelo"));
        assertThat(account.emailDi(opt)).isEqualTo(emailOpt);
        assertThat(account.statoDi(opt)).isEqualTo("ATTIVO");
    }

    @Test
    @DisplayName("Campi mancanti, non validi, non testuali o in più: 400 sul campo e referente invariato")
    void datiNonValidi() throws Exception {
        salva(sessioneOpt, "{\"nome\":\"\",\"cognome\":\"R0ssi\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.nome").value("Indica il nome del referente"))
                .andExpect(jsonPath("$.campi.cognome").value("Usa solo lettere, spazi, apostrofi, punti e trattini"));
        salva(sessioneOpt, "{\"nome\":42,\"cognome\":\"Rossi\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.nome").exists());
        salva(sessioneOpt, "{\"nome\":\"Maria\",\"cognome\":\"Rossi\",\"email\":\"altra@picus.test\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.referente").exists());

        assertThat(referenteNelDatabase(opt)).containsOnlyNulls();
        assertThat(account.emailDi(opt)).isEqualTo(emailOpt);
    }

    @Test
    @DisplayName("Ogni OPT cambia solo il proprio referente; Banco e operatori non usano la scheda")
    void soloLaPropriaOpt() throws Exception {
        UUID altra = account.opt(AccountConAccesso.email("altra"));
        salva(sessioneOpt, "{\"nome\":\"Maria\",\"cognome\":\"Rossi\"}").andExpect(status().isOk());

        assertThat(referenteNelDatabase(altra)).containsOnlyNulls();
        for (String email : new String[] { emailBanco(), emailOperatore() }) {
            MockHttpSession sessione = account.accedi(email);
            leggi(sessione).andExpect(status().isForbidden());
            salva(sessione, "{\"nome\":\"Luca\",\"cognome\":\"Bianchi\"}").andExpect(status().isForbidden());
        }
        assertThat(referenteNelDatabase(opt)).containsExactly("Maria", "Rossi");
    }

    @Test
    @DisplayName("Il Banco vede il referente aggiornato nella rubrica e nell'elenco Account, dove lo trova anche cercandolo")
    void visibileAlBanco() throws Exception {
        salva(sessioneOpt, "{\"nome\":\"Maria\",\"cognome\":\"Esposito\"}").andExpect(status().isOk());
        MockHttpSession banco = account.accedi(emailBanco());

        mvc.perform(get("/api/utenze/rubrica").param("ruolo", "OPT").session(banco).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[?(@.id == '" + opt + "')].referente").value("Maria Esposito"));
        String elenco = mvc.perform(get("/banco/dashboard/account").param("testo", "esposito").session(banco))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(elenco).contains("data-id=\"" + opt + "\"", "data-referente=\"Maria Esposito\"",
                "OPT · Referente Maria Esposito");
    }

    @Test
    @DisplayName("Un'OPT revocata non legge né cambia il referente")
    void optRevocata() throws Exception {
        mvc.perform(post("/api/opt/" + opt + "/revoca").session(account.accedi(emailBanco())).with(csrf()))
                .andExpect(status().isOk());

        leggi(sessioneOpt).andExpect(status().isUnauthorized());
        assertThat(referenteNelDatabase(opt)).containsOnlyNulls();
    }

    private ResultActions leggi(MockHttpSession sessione) throws Exception {
        return mvc.perform(get(URL).session(sessione).accept(MediaType.APPLICATION_JSON));
    }

    private ResultActions salva(MockHttpSession sessione, String corpo) throws Exception {
        return mvc.perform(put(URL).session(sessione).with(csrf()).accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private String emailBanco() {
        String email = AccountConAccesso.email("banco");
        account.banco(email);
        return email;
    }

    private String emailOperatore() {
        String email = AccountConAccesso.email("operatore");
        account.operatore(email);
        return email;
    }

    private String[] referenteNelDatabase(UUID id) {
        Map<String, Object> riga = jdbc.queryForMap(
                "select referente_nome, referente_cognome from utenze_profili_opt where account_id = ?", id);
        return new String[] { (String) riga.get("referente_nome"), (String) riga.get("referente_cognome") };
    }
}
