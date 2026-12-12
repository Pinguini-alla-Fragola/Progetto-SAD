package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import it.unina.picus.shared.IntegrazionePostgresql;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.net.URI;

import jakarta.servlet.http.Cookie;

/*Login dal form HTML ({@code POST /login}), logout e risposte senza sessione delle pagine HTML
(#25, #104), con la catena di sicurezza reale e PostgreSQL reale.
Ogni test usa email uniche e azzera il limitatore, così i test non dipendono dall'ordine.
*/
@DisplayName("Login dal form, logout e pagine HTML su PostgreSQL (#25)")
@IntegrazionePostgresql
class LoginFormELogoutPostgresTest {

    private static final String PASSWORD = "Password-di-prova-1";
    private static final BCryptPasswordEncoder BCRYPT_VELOCE = new BCryptPasswordEncoder(4);

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private LimitatoreAccessi limitatore;

    @BeforeEach
    void prepara() {
        limitatore.azzeraTutto();
    }

    // login dal form

    @Test
    @DisplayName("Credenziali corrette dal form: redirect a / e poi all'area del ruolo")
    void loginDalFormApreLaSessione() throws Exception {
        String email = nuovoAccount("OPT", "ATTIVO");
        MockHttpSession sessione = new MockHttpSession();

        MvcResult esito = mvc.perform(dalForm(email, PASSWORD, sessione)).andReturn();

        assertThat(esito.getResponse().getStatus()).isEqualTo(302);
        assertThat(esito.getResponse().getRedirectedUrl()).isEqualTo("/");
        assertThat(autenticata(sessione)).isTrue();
        MvcResult home = mvc.perform(get("/").session(sessione)).andReturn();
        assertThat(home.getResponse().getRedirectedUrl()).isEqualTo("/opt/dashboard");
    }

    @Test
    @DisplayName("Il login dal form ruota l'identificativo della sessione preesistente")
    void loginDalFormRuotaLaSessione() throws Exception {
        String email = nuovoAccount("OPT", "ATTIVO");
        MockHttpSession preesistente = new MockHttpSession();
        String idPrima = preesistente.getId();

        // Come il cookie del browser: la richiesta dichiara l'ID della sessione anonima.
        MvcResult esito = mvc.perform(dalForm(email, PASSWORD, preesistente)
                        .with(richiesta -> {
                            richiesta.setRequestedSessionId(idPrima);
                            return richiesta;
                        }))
                .andReturn();

        assertThat(esito.getResponse().getStatus()).isEqualTo(302);
        assertThat(esito.getResponse().getRedirectedUrl()).isEqualTo("/");
        MockHttpSession dopo = (MockHttpSession) esito.getRequest().getSession(false);
        assertThat(dopo).isNotNull();
        assertThat(autenticata(dopo)).isTrue();
        assertThat(dopo.getId()).isNotEqualTo(idPrima);
    }

    @Test
    @DisplayName("Dal form, credenziali errate e account non attivi danno tutti /login?error e nessuna sessione")
    void stessoEsitoPubblicoDalForm() throws Exception {
        String attivo = nuovoAccount("OPT", "ATTIVO");
        Map<String, String[]> casi = new LinkedHashMap<>();
        casi.put("email sconosciuta", new String[] {"sconosciuta-" + UUID.randomUUID() + "@picus.test", PASSWORD});
        casi.put("password errata", new String[] {attivo, "sbagliata"});
        casi.put("account revocato", new String[] {nuovoAccount("OPT", "REVOCATO"), PASSWORD});
        casi.put("account in attesa di attivazione", new String[] {nuovoAccount("OPT", "IN_ATTESA_DI_ATTIVAZIONE"), PASSWORD});

        for (Map.Entry<String, String[]> caso : casi.entrySet()) {
            MockHttpSession sessione = new MockHttpSession();
            MvcResult esito = mvc.perform(dalForm(caso.getValue()[0], caso.getValue()[1], sessione)).andReturn();

            assertThat(esito.getResponse().getRedirectedUrl()).as(caso.getKey()).isEqualTo("/login?error");
            assertThat(autenticata(sessione)).as("sessione autenticata dopo: " + caso.getKey()).isFalse();
        }
    }

    @Test
    @DisplayName("Dal form, dopo cinque tentativi falliti il sesto rimanda a /login?attesa anche con la password giusta")
    void bloccoDalForm() throws Exception {
        String email = nuovoAccount("OPT", "ATTIVO");
        for (int i = 0; i < LimitatoreAccessi.MAX_FALLIMENTI; i++) {
            assertThat(mvc.perform(dalForm(email, "sbagliata", null)).andReturn().getResponse().getRedirectedUrl())
                    .isEqualTo("/login?error");
        }
        MockHttpSession sessione = new MockHttpSession();

        MvcResult bloccato = mvc.perform(dalForm(email, PASSWORD, sessione)).andReturn();

        assertThat(bloccato.getResponse().getRedirectedUrl()).isEqualTo("/login?attesa");
        assertThat(autenticata(sessione)).isFalse();
    }

    @Test
    @DisplayName("Il limite è unico per JSON e form: i fallimenti via API bloccano anche il form")
    void limiteCondivisoTraJsonEForm() throws Exception {
        String email = nuovoAccount("OPT", "ATTIVO");
        for (int i = 0; i < LimitatoreAccessi.MAX_FALLIMENTI; i++) {
            MvcResult fallito = mvc.perform(post("/api/auth/login").with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"password\":\"sbagliata\"}")).andReturn();
            assertThat(fallito.getResponse().getStatus()).isEqualTo(401);
        }

        MvcResult bloccato = mvc.perform(dalForm(email, PASSWORD, null)).andReturn();

        assertThat(bloccato.getResponse().getRedirectedUrl()).isEqualTo("/login?attesa");
    }

    @Test
    @DisplayName("Una pagina HTML richiesta senza sessione viene riaperta dopo il login dal form")
    void ritornoAllaPaginaRichiesta() throws Exception {
        String email = nuovoAccount("OPT", "ATTIVO");
        MockHttpSession sessione = new MockHttpSession();
        MvcResult anonimo = mvc.perform(get("/opt/dashboard").accept(MediaType.TEXT_HTML).session(sessione)).andReturn();
        assertThat(anonimo.getResponse().getStatus()).isEqualTo(302);

        MvcResult esito = mvc.perform(dalForm(email, PASSWORD, sessione)).andReturn();

        String destinazione = esito.getResponse().getRedirectedUrl();
        assertThat(destinazione).isNotNull();
        assertThat(URI.create(destinazione).getPath())
                .as("destinazione dopo il login: " + destinazione)
                .isEqualTo("/opt/dashboard");    }

    // risposte senza sessione

    @Test
    @DisplayName("Senza sessione una pagina HTML rimanda al login (302), una richiesta JSON o XHR riceve 401 senza redirect")
    void senzaSessionePaginaEApi() throws Exception {
        MvcResult pagina = mvc.perform(get("/opt/dashboard").accept(MediaType.TEXT_HTML)).andReturn();
        assertThat(pagina.getResponse().getStatus()).isEqualTo(302);
        assertThat(pagina.getResponse().getRedirectedUrl()).isNotNull();
        assertThat(pagina.getResponse().getRedirectedUrl()).contains("/login");

        MvcResult json = mvc.perform(get("/opt/dashboard").accept(MediaType.APPLICATION_JSON)).andReturn();
        assertThat(json.getResponse().getStatus()).isEqualTo(401);
        assertThat(json.getResponse().getHeader("Location")).isNull();

        MvcResult xhr = mvc.perform(get("/opt/dashboard").header("X-Requested-With", "XMLHttpRequest")).andReturn();
        assertThat(xhr.getResponse().getStatus()).isEqualTo(401);
        assertThat(xhr.getResponse().getHeader("Location")).isNull();
    }

    // logout

    @Test
    @DisplayName("Logout dal form: redirect a /login?logout, sessione chiusa e cookie di sessione cancellato")
    void logoutDalForm() throws Exception {
        MockHttpSession sessione = accediDalForm(nuovoAccount("OPT", "ATTIVO"));

        MvcResult esito = mvc.perform(post("/logout").with(csrf()).session(sessione)).andReturn();

        assertThat(esito.getResponse().getRedirectedUrl()).isEqualTo("/login?logout");
        assertThat(sessione.isInvalid()).isTrue();
        assertCookieDiSessioneCancellato(esito);
        assertThat(mvc.perform(get("/api/richieste/mie").session(sessione)).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("Logout via API: 204 e cookie di sessione cancellato")
    void logoutApiCancellaIlCookie() throws Exception {
        MockHttpSession sessione = accediDalForm(nuovoAccount("OPT", "ATTIVO"));

        MvcResult esito = mvc.perform(post("/api/auth/logout").with(csrf()).session(sessione)).andReturn();

        assertThat(esito.getResponse().getStatus()).isEqualTo(204);
        assertThat(sessione.isInvalid()).isTrue();
        assertCookieDiSessioneCancellato(esito);
    }

    @Test
    @DisplayName("Logout dal form senza token CSRF: 403 e la sessione resta valida")
    void logoutDalFormSenzaToken() throws Exception {
        MockHttpSession sessione = accediDalForm(nuovoAccount("OPT", "ATTIVO"));

        MvcResult esito = mvc.perform(post("/logout").accept(MediaType.TEXT_HTML).session(sessione)).andReturn();

        assertThat(esito.getResponse().getStatus()).isEqualTo(403);
        assertThat(sessione.isInvalid()).isFalse();
        assertThat(autenticata(sessione)).isTrue();
    }

    // supporto

    private MockHttpServletRequestBuilder dalForm(String email, String password, MockHttpSession sessione) {
        MockHttpServletRequestBuilder richiesta = post("/login").with(csrf())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("username", email)
                .param("password", password);
        if (sessione != null) {
            richiesta.session(sessione);
        }
        return richiesta;
    }

    /** Login dal form con credenziali valide, redirect a / atteso. */
    private MockHttpSession accediDalForm(String email) throws Exception {
        MockHttpSession sessione = new MockHttpSession();
        MvcResult esito = mvc.perform(dalForm(email, PASSWORD, sessione)).andReturn();
        assertThat(esito.getResponse().getRedirectedUrl()).isEqualTo("/");
        assertThat(autenticata(sessione)).isTrue();
        return sessione;
    }

    private String nuovoAccount(String ruolo, String stato) {
        UUID id = UUID.randomUUID();
        String email = "t-" + id + "@picus.test";
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, ?, ?)
                """, id, email, BCRYPT_VELOCE.encode(PASSWORD), "Account di prova", ruolo, stato);
        return email;
    }

    private static void assertCookieDiSessioneCancellato(MvcResult esito) {
        Cookie cookie = esito.getResponse().getCookie("JSESSIONID");
        assertThat(cookie).as("il logout deve inviare la cancellazione del cookie JSESSIONID").isNotNull();
        assertThat(cookie.getMaxAge()).isEqualTo(0);
    }

    private static boolean autenticata(MockHttpSession sessione) {
        return sessione != null && !sessione.isInvalid()
                && sessione.getAttribute(SPRING_SECURITY_CONTEXT_KEY) != null;
    }
}