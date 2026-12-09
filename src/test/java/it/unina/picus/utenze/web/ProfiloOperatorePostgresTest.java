package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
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

/**
 * Profilo dell'operatore: nome, cognome e comuni di lavoro che corregge da sé, con la catena di sicurezza e PostgreSQL
 * reali. L'operatore di prova lavora a Napoli, il comune scelto dal Banco.
 */
@IntegrazionePostgresql
@DisplayName("Profilo dell'operatore su PostgreSQL")
class ProfiloOperatorePostgresTest {

    private static final String URL = "/api/operatore/profilo";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private LimitatoreAccessi limitatore;

    private AccountConAccesso account;
    private String emailOperatore;
    private UUID operatore;
    private MockHttpSession sessione;

    @BeforeEach
    void prepara() throws Exception {
        new DatiSintetici(jdbc).svuota();
        limitatore.azzeraTutto();
        account = new AccountConAccesso(jdbc, mvc, encoder);
        emailOperatore = AccountConAccesso.email("operatore");
        operatore = account.operatore(emailOperatore);
        sessione = account.accedi(emailOperatore);
    }

    @Test
    @DisplayName("Un operatore creato prima della V70 legge il nome dell'account diviso al primo spazio")
    void nomeDellAccountDiviso() throws Exception {
        leggi(sessione).andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Account"))
                .andExpect(jsonPath("$.cognome").value("OPERATORE"))
                .andExpect(jsonPath("$.email").value(emailOperatore));
    }

    @Test
    @DisplayName("Nome e cognome ripuliti diventano il nome dell'account, nella pagina e per il Banco")
    void salvaERinomina() throws Exception {
        salva(sessione, "{\"nome\":\"  Maria   Rosa \",\"cognome\":\"De Luca\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Maria Rosa"))
                .andExpect(jsonPath("$.cognome").value("De Luca"))
                .andExpect(jsonPath("$.email").value(emailOperatore));

        Map<String, Object> profilo = jdbc.queryForMap(
                "select nome, cognome from utenze_profili_operatore where account_id = ?", operatore);
        assertThat(profilo).containsEntry("nome", "Maria Rosa").containsEntry("cognome", "De Luca");
        assertThat(jdbc.queryForObject("select nome from utenze_account where id = ?", String.class, operatore))
                .isEqualTo("Maria Rosa De Luca");
        assertThat(account.emailDi(operatore)).isEqualTo(emailOperatore);

        String pagina = mvc.perform(get("/operatore/dashboard").session(account.accedi(emailOperatore)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(pagina).contains("id=\"modulo-profilo-operatore\"", "value=\"Maria Rosa\"", "value=\"De Luca\"",
                "Maria Rosa De Luca");
    }

    @Test
    @DisplayName("Campi mancanti, non validi, non testuali o in più: 400 sui campi e nome invariato")
    void datiNonValidi() throws Exception {
        salva(sessione, "{\"nome\":\" \",\"cognome\":\"R0ssi\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.nome").value("Indica il tuo nome"))
                .andExpect(jsonPath("$.campi.cognome").value("Usa solo lettere, spazi, apostrofi, punti e trattini"));
        salva(sessione, "{\"nome\":[\"Maria\"],\"cognome\":\"Rossi\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.nome").exists());
        salva(sessione, "{\"nome\":\"Maria\",\"cognome\":\"Rossi\",\"email\":\"altra@picus.test\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.profilo").exists());

        assertThat(jdbc.queryForObject("select nome from utenze_account where id = ?", String.class, operatore))
                .isEqualTo("Account OPERATORE");
        assertThat(account.emailDi(operatore)).isEqualTo(emailOperatore);
    }

    @Test
    @DisplayName("Senza comuni aggiunti il profilo ha solo il comune scelto dal Banco")
    void soloComuneDelBanco() throws Exception {
        leggi(sessione).andExpect(status().isOk())
                .andExpect(jsonPath("$.comuneBanco.codice").value("napoli"))
                .andExpect(jsonPath("$.comuneBanco.nome").value("Napoli"))
                .andExpect(jsonPath("$.altriComuni").isEmpty());
    }

    @Test
    @DisplayName("I comuni aggiunti si salvano con il codice del catalogo, senza ripetizioni e senza quello del Banco")
    void salvaComuni() throws Exception {
        salva(sessione, "{\"nome\":\"Maria\",\"cognome\":\"Rossi\",\"comuni\":[\"pozzuoli\",\"063059\",\"napoli\",\"portici\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.comuneBanco.codice").value("napoli"))
                .andExpect(jsonPath("$.altriComuni[*].codice").value(contains("portici", "pozzuoli")))
                .andExpect(jsonPath("$.altriComuni[*].nome").value(contains("Portici", "Pozzuoli")));

        assertThat(comuniSalvati()).containsExactlyInAnyOrder("portici", "pozzuoli");
        leggi(sessione).andExpect(jsonPath("$.altriComuni[*].codice").value(contains("portici", "pozzuoli")));

        String pagina = mvc.perform(get("/operatore/dashboard").session(sessione))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(pagina).contains("Dove lavori", "data-codice=\"napoli\"", "scelto dal Banco",
                "data-codice=\"portici\"", "aria-label=\"Togli Pozzuoli\"", "id=\"profilo-comune-nuovo\"");
    }

    @Test
    @DisplayName("Senza «comuni» nel corpo restano quelli salvati; una lista vuota li toglie tutti")
    void comuniAssentiOVuoti() throws Exception {
        salva(sessione, "{\"nome\":\"Maria\",\"cognome\":\"Rossi\",\"comuni\":[\"portici\"]}")
                .andExpect(status().isOk());

        salva(sessione, "{\"nome\":\"Anna\",\"cognome\":\"Rossi\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.altriComuni[*].codice").value(contains("portici")));
        assertThat(comuniSalvati()).containsExactly("portici");

        salva(sessione, "{\"nome\":\"Anna\",\"cognome\":\"Rossi\",\"comuni\":[]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.altriComuni").isEmpty());
        assertThat(comuniSalvati()).isEmpty();
    }

    @Test
    @DisplayName("Comuni sconosciuti, non testuali o troppi: 400 su «comuni» e nulla cambia")
    void comuniNonValidi() throws Exception {
        salva(sessione, "{\"nome\":\"Maria\",\"cognome\":\"Rossi\",\"comuni\":[\"portici\"]}")
                .andExpect(status().isOk());

        salva(sessione, "{\"nome\":\"Anna\",\"cognome\":\"Rossi\",\"comuni\":[\"pozzuoli\",\"comune-inesistente\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.comuni").value("Scegli i comuni dall'elenco"));
        salva(sessione, "{\"nome\":\"Anna\",\"cognome\":\"Rossi\",\"comuni\":[\"pozzuoli\",null]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.comuni").exists());
        salva(sessione, "{\"nome\":\"Anna\",\"cognome\":\"Rossi\",\"comuni\":[42]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.comuni").exists());
        salva(sessione, "{\"nome\":\"Anna\",\"cognome\":\"Rossi\",\"comuni\":\"pozzuoli\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.comuni").exists());
        List<String> sedici = jdbc.queryForList(
                "select codice from catalogo_comuni where codice <> 'napoli' order by codice limit 16", String.class);
        salva(sessione, "{\"nome\":\"Anna\",\"cognome\":\"Rossi\",\"comuni\":[\""
                + String.join("\",\"", sedici) + "\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.comuni").value("Puoi indicare fino a 15 comuni oltre a quello scelto dal Banco"));

        assertThat(comuniSalvati()).containsExactly("portici");
        assertThat(jdbc.queryForObject("select nome from utenze_account where id = ?", String.class, operatore))
                .isEqualTo("Maria Rossi");
    }

    @Test
    @DisplayName("Quindici comuni oltre a quello del Banco si salvano, anche se la pagina rimanda quello del Banco")
    void quindiciComuni() throws Exception {
        List<String> quindici = jdbc.queryForList(
                "select codice from catalogo_comuni where codice <> 'napoli' order by codice limit 15", String.class);
        List<String> conBanco = new ArrayList<>(quindici);
        conBanco.add("napoli");

        salva(sessione, "{\"nome\":\"Maria\",\"cognome\":\"Rossi\",\"comuni\":[\""
                + String.join("\",\"", conBanco) + "\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.altriComuni.length()").value(15));

        assertThat(comuniSalvati()).containsExactlyInAnyOrderElementsOf(quindici);
    }

    @Test
    @DisplayName("OPT e Banco non usano il profilo dell'operatore")
    void soloOperatori() throws Exception {
        String emailOpt = AccountConAccesso.email("opt");
        account.opt(emailOpt);
        String emailBanco = AccountConAccesso.email("banco");
        account.banco(emailBanco);

        for (String email : new String[] { emailOpt, emailBanco }) {
            MockHttpSession altra = account.accedi(email);
            leggi(altra).andExpect(status().isForbidden());
            salva(altra, "{\"nome\":\"Luca\",\"cognome\":\"Bianchi\"}").andExpect(status().isForbidden());
        }
    }

    private List<String> comuniSalvati() {
        return jdbc.queryForList("select comune_codice from utenze_operatori_comuni where account_id = ?",
                String.class, operatore);
    }

    private ResultActions leggi(MockHttpSession sessione) throws Exception {
        return mvc.perform(get(URL).session(sessione).accept(MediaType.APPLICATION_JSON));
    }

    private ResultActions salva(MockHttpSession sessione, String corpo) throws Exception {
        return mvc.perform(put(URL).session(sessione).with(csrf()).accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }
}
