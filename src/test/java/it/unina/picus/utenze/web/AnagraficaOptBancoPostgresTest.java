package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
 * Il Banco cambia denominazione e comune di un'OPT dal dettaglio dell'account, con PostgreSQL e sicurezza reali: l'OPT
 * li vede nel profilo ma non può cambiarli.
 */
@IntegrazionePostgresql
@DisplayName("Denominazione e comune di un'OPT cambiati dal Banco su PostgreSQL")
class AnagraficaOptBancoPostgresTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private LimitatoreAccessi limitatore;

    private AccountConAccesso account;
    private MockHttpSession banco;

    @BeforeEach
    void prepara() throws Exception {
        new DatiSintetici(jdbc).svuota();
        limitatore.azzeraTutto();
        account = new AccountConAccesso(jdbc, mvc, encoder);
        String emailBanco = AccountConAccesso.email("banco");
        account.banco(emailBanco);
        banco = account.accedi(emailBanco);
    }

    @Test
    @DisplayName("Nuova denominazione e nuovo comune: salvati, la sede dell'OPT si cancella e l'elenco li mostra")
    void cambiaDenominazioneEComune() throws Exception {
        UUID opt = account.opt(AccountConAccesso.email("opt"));
        jdbc.update("""
                update utenze_profili_opt set sede_indirizzo = 'Via Roma 1', sede_latitudine = 40.85,
                    sede_longitudine = 14.26 where account_id = ?
                """, opt);

        aggiorna(banco, opt, "{\"nome\": \"  OPT Nuova  \", \"comune\": \" PORTICI \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value(opt.toString()))
                .andExpect(jsonPath("$.nome").value("OPT Nuova"))
                .andExpect(jsonPath("$.comuneCodice").value("portici"))
                .andExpect(jsonPath("$.comune").value("Portici"))
                .andExpect(jsonPath("$.sedeCancellata").value(true));

        assertThat(jdbc.queryForObject("select nome from utenze_account where id = ?", String.class, opt))
                .isEqualTo("OPT Nuova");
        assertThat(jdbc.queryForMap("select comune_codice, sede_indirizzo, sede_latitudine from utenze_profili_opt"
                + " where account_id = ?", opt))
                .containsEntry("comune_codice", "portici").containsEntry("sede_indirizzo", null)
                .containsEntry("sede_latitudine", null);
        mvc.perform(get("/api/utenze/account").param("ruolo", "OPT").session(banco))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[0].nome").value("OPT Nuova"))
                .andExpect(jsonPath("$.elementi[0].comune").value("Portici"))
                .andExpect(jsonPath("$.elementi[0].comuneCodice").value("portici"));
    }

    @Test
    @DisplayName("Solo la denominazione: il comune e la sede restano")
    void soloDenominazione() throws Exception {
        UUID opt = account.opt(AccountConAccesso.email("opt"));
        jdbc.update("""
                update utenze_profili_opt set sede_indirizzo = 'Via Roma 1', sede_latitudine = 40.85,
                    sede_longitudine = 14.26 where account_id = ?
                """, opt);

        aggiorna(banco, opt, "{\"nome\": \"OPT Rinominata\", \"comune\": \"napoli\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sedeCancellata").value(false));

        assertThat(jdbc.queryForObject("select sede_indirizzo from utenze_profili_opt where account_id = ?",
                String.class, opt)).isEqualTo("Via Roma 1");
    }

    @Test
    @DisplayName("Campi vuoti o comune sconosciuto: 400 sul campo, nulla cambia")
    void datiNonValidi() throws Exception {
        UUID opt = account.opt(AccountConAccesso.email("opt"));
        String prima = jdbc.queryForObject("select nome from utenze_account where id = ?", String.class, opt);

        aggiorna(banco, opt, "{\"nome\": \" \", \"comune\": \"napoli\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.nome").exists());
        aggiorna(banco, opt, "{\"nome\": \"OPT\", \"comune\": \"atlantide\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.comune").exists());
        aggiorna(banco, opt, "{\"nome\": \"OPT\", \"comune\": \"napoli\", \"email\": \"x@picus.test\"}")
                .andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("select nome from utenze_account where id = ?", String.class, opt))
                .isEqualTo(prima);
    }

    @Test
    @DisplayName("Un operatore o un'OPT revocata non si modificano da qui: 409")
    void accountNonModificabili() throws Exception {
        UUID operatore = account.operatore(AccountConAccesso.email("operatore"));
        UUID revocata = account.opt(AccountConAccesso.email("revocata"));
        mvc.perform(post("/api/opt/" + revocata + "/revoca").session(banco).with(csrf())).andExpect(status().isOk());

        aggiorna(banco, operatore, "{\"nome\": \"Nuovo\", \"comune\": \"napoli\"}").andExpect(status().isConflict());
        aggiorna(banco, revocata, "{\"nome\": \"Nuovo\", \"comune\": \"napoli\"}").andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Solo il Banco: l'OPT stessa riceve 403 e i suoi dati non cambiano")
    void soloIlBanco() throws Exception {
        String email = AccountConAccesso.email("opt");
        UUID opt = account.opt(email);
        MockHttpSession sessioneOpt = account.accedi(email);

        aggiorna(sessioneOpt, opt, "{\"nome\": \"Fatto da me\", \"comune\": \"portici\"}")
                .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("select comune_codice from utenze_profili_opt where account_id = ?",
                String.class, opt)).isEqualTo("napoli");
    }

    private ResultActions aggiorna(MockHttpSession sessione, UUID opt, String corpo) throws Exception {
        return mvc.perform(put("/api/opt/" + opt + "/anagrafica").session(sessione).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }
}
