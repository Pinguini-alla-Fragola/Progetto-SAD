package it.unina.picus.rendicontazione.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

import it.unina.picus.rendicontazione.applicazione.CalendarioMonitoraggioDiProva;
import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;

/**
 * Confine CSRF delle scritture: il servizio autorizza solo il token utente in {@code Authorization: Bearer}, che un
 * browser non allega da solo a una richiesta di un altro sito. Le scritture con Bearer passano; quelle che portano solo
 * un cookie o una sessione ricevono 403 dalla protezione CSRF del resource server; senza credenziali la risposta è 401
 * o 403. Nessuna richiesta respinta lascia una scheda o una versione nuova.
 */
@IntegrazioneServizio
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@DisplayName("Confine CSRF delle scritture del servizio")
class ConfineCsrfIntegrazioneTest {

    private static final String SCHEDE = "/api/monitoraggio/schede";
    private static final String SCHEDA = """
            {"inquadramento":{"luogoNascita":"Napoli","dataNascita":"1985-08-01",
            "contratto":"PART_TIME_INDETERMINATO","livello":"D1","costoOrario":18.4},
            "figure":[{"figura":"6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001","ore":%d}],
            "attivita":{"nuclei":{"incontrati":1,"serviziPubblici":0,"serviziPrivati":0},
            "destinatari":{"donne":1,"uomini":0},"eta":{"minori":0,"da18a29":1,"da30a64":0,"da65":0},
            "diCui":{"disabilita":0,"paesiTerzi":0,"stranieriMinoranze":0,"senzaDimora":0}}}""";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;

    private CompilatoriDiProva dati;
    private UUID marco;

    @BeforeEach
    void prepara() {
        calendario.dopo(2026, 2);
        dati = new CompilatoriDiProva(jdbc);
        dati.svuota();
        marco = dati.operatore("Marco", "Esposito", "INTERNO_BANCO", "SPSMRC85M01F839K");
    }

    @AfterEach
    void ripristina() {
        calendario.ripristina();
        dati.svuota();
    }

    @Test
    @DisplayName("Invio e rettifica con Bearer valido passano")
    void scrittureConBearer() throws Exception {
        UUID scheda = inviaConBearer();
        jdbc.update("update finestre_rettifica set correzioni_abilitate = true where tipo = 'OPERATORE'");

        mvc.perform(rettifica(scheda).with(dati.token(marco)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versione").value(2));
    }

    @Test
    @DisplayName("Invio e rettifica con solo un cookie ricevono 403 e non scrivono nulla")
    void scrittureConSoloUnCookie() throws Exception {
        Cookie sessione = new Cookie("JSESSIONID", "sessione-del-browser");
        mvc.perform(invio().cookie(sessione)).andExpect(status().isForbidden());
        assertThat(schede()).isZero();

        UUID scheda = inviaConBearer();
        jdbc.update("update finestre_rettifica set correzioni_abilitate = true where tipo = 'OPERATORE'");
        mvc.perform(rettifica(scheda).cookie(sessione)).andExpect(status().isForbidden());
        assertThat(versione(scheda)).isEqualTo(1);
    }

    @Test
    @DisplayName("Invio e rettifica con una sessione già autenticata ricevono 403 e non scrivono nulla")
    void scrittureConSoloUnaSessione() throws Exception {
        MockHttpSession sessione = sessioneAutenticata(marco);
        mvc.perform(invio().session(sessione)).andExpect(status().isForbidden());
        assertThat(schede()).isZero();

        UUID scheda = inviaConBearer();
        jdbc.update("update finestre_rettifica set correzioni_abilitate = true where tipo = 'OPERATORE'");
        mvc.perform(rettifica(scheda).session(sessione)).andExpect(status().isForbidden());
        assertThat(versione(scheda)).isEqualTo(1);
    }

    @Test
    @DisplayName("Invio e rettifica senza credenziali ricevono 401 o 403 e non scrivono nulla")
    void scrittureSenzaCredenziali() throws Exception {
        mvc.perform(invio()).andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(401, 403));
        assertThat(schede()).isZero();

        UUID scheda = inviaConBearer();
        jdbc.update("update finestre_rettifica set correzioni_abilitate = true where tipo = 'OPERATORE'");
        mvc.perform(rettifica(scheda))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(401, 403));
        assertThat(versione(scheda)).isEqualTo(1);
    }

    private UUID inviaConBearer() throws Exception {
        String risposta = mvc.perform(invio().with(dati.token(marco))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(risposta, "$.id"));
    }

    private static MockHttpServletRequestBuilder invio() {
        return post(SCHEDE).param("anno", "2026").param("trimestre", "2")
                .contentType(MediaType.APPLICATION_JSON).content(SCHEDA.formatted(10));
    }

    private static MockHttpServletRequestBuilder rettifica(UUID scheda) {
        return put(SCHEDE + "/" + scheda).param("versione", "1")
                .contentType(MediaType.APPLICATION_JSON).content(SCHEDA.formatted(12));
    }

    /** Sessione con dentro l'autenticazione di un utente, come la lascerebbe un servizio con login a sessione. */
    private static MockHttpSession sessioneAutenticata(UUID account) {
        Jwt token = Jwt.withTokenValue("token-in-sessione").header("alg", "EdDSA").subject(account.toString())
                .claim("ruolo", "OPERATORE").build();
        MockHttpSession sessione = new MockHttpSession();
        sessione.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(
                new JwtAuthenticationToken(token, List.of(new SimpleGrantedAuthority("ROLE_OPERATORE")))));
        return sessione;
    }

    private int schede() {
        return jdbc.queryForObject("select count(*) from schede", Integer.class);
    }

    private int versione(UUID scheda) {
        return jdbc.queryForObject("select numero_versione from schede where id = ?", Integer.class, scheda);
    }
}
