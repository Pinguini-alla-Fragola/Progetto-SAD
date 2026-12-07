package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Account con una password vera, per i test che entrano dal login JSON: referente, cambio email e riattivazione.
 * Gli indirizzi sono unici, così i test non dipendono dall'ordine.
 */
final class AccountConAccesso {

    static final String PASSWORD = "Password-di-prova-402";

    private final JdbcTemplate jdbc;
    private final MockMvc mvc;
    private final PasswordEncoder encoder;

    AccountConAccesso(JdbcTemplate jdbc, MockMvc mvc, PasswordEncoder encoder) {
        this.jdbc = jdbc;
        this.mvc = mvc;
        this.encoder = encoder;
    }

    /** Indirizzo nuovo, in minuscolo, con il prefisso indicato. */
    static String email(String prefisso) {
        return prefisso + "-" + UUID.randomUUID() + "@picus.test";
    }

    /** OPT attiva con profilo nel comune di Napoli. */
    UUID opt(String email) {
        UUID id = account(email, "OPT");
        jdbc.update("insert into utenze_profili_opt (account_id, codice_struttura, comune_codice) values (?, ?, 'napoli')",
                id, "R-" + id.toString().replace("-", "").substring(0, 20));
        return id;
    }

    /** Operatore attivo, interno del Banco, a Napoli. */
    UUID operatore(String email) {
        UUID id = account(email, "OPERATORE");
        jdbc.update("""
                insert into utenze_profili_operatore (account_id, tipologia, comune_codice, centro_picus)
                values (?, 'INTERNO_BANCO', 'napoli', false)
                """, id);
        return id;
    }

    UUID banco(String email) {
        return account(email, "BANCO");
    }

    /** Accede con il login JSON e restituisce la sessione aperta. */
    MockHttpSession accedi(String email) throws Exception {
        MvcResult esito = login(email);
        assertThat(esito.getResponse().getStatus()).as("accesso di " + email).isEqualTo(204);
        return (MockHttpSession) esito.getRequest().getSession(false);
    }

    /** Stato HTTP del login JSON con la password di prova. */
    int statoAccesso(String email) throws Exception {
        return login(email).getResponse().getStatus();
    }

    String emailDi(UUID account) {
        return jdbc.queryForObject("select email from utenze_account where id = ?", String.class, account);
    }

    String statoDi(UUID account) {
        return jdbc.queryForObject("select stato from utenze_account where id = ?", String.class, account);
    }

    private MvcResult login(String email) throws Exception {
        return mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn();
    }

    private UUID account(String email, String ruolo) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, ?, 'ATTIVO')
                """, id, email, encoder.encode(PASSWORD), "Account " + ruolo, ruolo);
        return id;
    }
}
