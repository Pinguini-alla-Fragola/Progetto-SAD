package it.unina.picus.utenze.web;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

@IntegrazionePostgresql
@TestPropertySource(properties = "picus.utenze.impostazioni-banco.password=" + SbloccoImpostazioniIntegrazioneTest.PASSWORD)
@DisplayName("Sblocco delle impostazioni del Banco con la password delle impostazioni")
class SbloccoImpostazioniIntegrazioneTest {

    static final String PASSWORD = "impostazioni-di-prova-42";
    private static final String PASSWORD_ACCOUNT = "account-" + UUID.randomUUID();
    private static final String SBLOCCO = "/api/impostazioni/sblocco";
    private static final String CONFIGURAZIONE = "/api/monitoraggio/configurazione-opt";
    private static final String REGOLE_SCHEDE = "/api/monitoraggio/configurazione-schede";
    private static final String PRIVACY = "/api/richieste/privacy";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private UUID banco;
    private UUID opt;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco");
        opt = dati.opt("OPT A", "napoli");
        jdbc.update("update utenze_account set password_hash = ?", encoder.encode(PASSWORD_ACCOUNT));
    }

    @AfterEach
    void svuota() {
        dati.svuota();
    }

    @Test
    @DisplayName("Senza sblocco il Banco riceve 403 con il codice delle impostazioni bloccate, su lettura e modifica")
    void bloccatePerImpostazionePredefinita() throws Exception {
        Sessione sessione = accedi(banco);
        sessione.esegui(get(SBLOCCO)).andExpect(status().isOk())
                .andExpect(jsonPath("$.protezioneAttiva").value(true))
                .andExpect(jsonPath("$.sbloccate").value(false))
                .andExpect(jsonPath("$.scadenza").doesNotExist())
                .andExpect(jsonPath("$.secondiRimanenti").value(0))
                .andExpect(jsonPath("$.minutiInattivita").value(15));
        bloccata(sessione.esegui(get(CONFIGURAZIONE)));
        bloccata(sessione.esegui(get(REGOLE_SCHEDE)));
        bloccata(sessione.esegui(get(PRIVACY)));
        bloccata(sessione.modifica(put(CONFIGURAZIONE), "{\"correzioniAbilitate\": true, \"versioneRecord\": 0}"));
        bloccata(sessione.modifica(put(PRIVACY), "{\"oscuramentoAttivo\": false, \"versioneRecord\": 0}"));
    }

    @Test
    @DisplayName("La password giusta sblocca, cambia l'identificativo di sessione e apre le impostazioni")
    void passwordGiustaSblocca() throws Exception {
        Sessione sessione = accedi(banco);
        String primaId = sessione.id();
        sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": \"" + PASSWORD + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sbloccate").value(true))
                .andExpect(jsonPath("$.scadenza").isString())
                .andExpect(jsonPath("$.secondiRimanenti").value(allOf(greaterThan(890), lessThanOrEqualTo(900))));
        assertNotEquals(primaId, sessione.id());
        sessione.esegui(get(CONFIGURAZIONE)).andExpect(status().isOk());
        sessione.esegui(get(REGOLE_SCHEDE)).andExpect(status().isOk());
        sessione.esegui(get(PRIVACY)).andExpect(status().isOk());
        sessione.esegui(get(SBLOCCO)).andExpect(jsonPath("$.sbloccate").value(true));
    }

    @Test
    @DisplayName("Una password sbagliata o vuota resta un errore sul campo e non sblocca")
    void passwordSbagliata() throws Exception {
        Sessione sessione = accedi(banco);
        sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": \"non-e-questa-123\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.password").value(SbloccoImpostazioniController.MESSAGGIO_ERRATA));
        sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": \"  \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.password").value("Scrivi la password delle impostazioni."));
        sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": 123456789012}")
                .andExpect(status().isBadRequest());
        sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": \"x\", \"altro\": 1}")
                .andExpect(status().isBadRequest());
        bloccata(sessione.esegui(get(CONFIGURAZIONE)));
    }

    @Test
    @DisplayName("Dopo 5 tentativi sbagliati il sesto, anche giusto, aspetta: 429")
    void troppiTentativi() throws Exception {
        Sessione sessione = accedi(banco);
        for (int i = 0; i < 5; i++) {
            sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": \"sbagliata-numero-" + i + "\"}")
                    .andExpect(status().isBadRequest());
        }
        sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": \"" + PASSWORD + "\"}")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.campi.password").value(SbloccoImpostazioniController.MESSAGGIO_TROPPI_TENTATIVI));
        bloccata(sessione.esegui(get(CONFIGURAZIONE)));
    }

    @Test
    @DisplayName("«Blocca» richiude subito le impostazioni e lo stato lo conferma; ripeterlo non è un errore")
    void bloccaRichiude() throws Exception {
        Sessione sessione = accedi(banco);
        sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": \"" + PASSWORD + "\"}").andExpect(status().isOk());
        sessione.modifica(delete(SBLOCCO), null).andExpect(status().isNoContent());
        bloccata(sessione.esegui(get(CONFIGURAZIONE)));
        sessione.esegui(get(SBLOCCO)).andExpect(jsonPath("$.sbloccate").value(false))
                .andExpect(jsonPath("$.secondiRimanenti").value(0));
        sessione.modifica(delete(SBLOCCO), null).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("«Blocca» senza token CSRF, da un'OPT o senza sessione non risponde come un blocco riuscito")
    void bloccaNonRiuscito() throws Exception {
        Sessione sessione = accedi(banco);
        sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": \"" + PASSWORD + "\"}").andExpect(status().isOk());
        assertEquals(403, sessione.esegui(delete(SBLOCCO)).andReturn().getResponse().getStatus());
        sessione.esegui(get(CONFIGURAZIONE)).andExpect(status().isOk());
        diniegoSenzaCorpo(accedi(opt).modifica(delete(SBLOCCO), null));
        TestSecurityContextHolder.clearContext();
        assertEquals(401, mvc.perform(delete(SBLOCCO).accept(MediaType.APPLICATION_JSON)).andReturn()
                .getResponse().getStatus());
    }

    @Test
    @DisplayName("Senza JavaScript il modulo di sblocco non si può inviare e non andrebbe mai in GET")
    void moduloSenzaJavaScript() throws Exception {
        Sessione sessione = accedi(banco);
        TestSecurityContextHolder.clearContext();
        String pagina = mvc.perform(get("/banco/dashboard").session(sessione.http).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String modulo = trova(pagina, "<form[^>]*data-sblocco-form[^>]*>");
        assertTrue(modulo.contains("method=\"post\""), modulo);
        assertTrue(trova(pagina, "<input[^>]*id=\"sblocco-password\"[^>]*>").matches("(?s).*\\sdisabled[\\s>=].*"));
        assertTrue(trova(pagina, "<button class=\"btn btn-primary\" type=\"submit\"[^>]*>Sblocca").contains("disabled"));
        assertTrue(trova(pagina, "<div[^>]*data-impostazioni-contenuto[^>]*>").contains("hidden"));
    }

    @Test
    @DisplayName("Il segnale di attività rinnova uno sblocco valido e non apre impostazioni bloccate né ad altri ruoli")
    void attivita() throws Exception {
        Sessione sessione = accedi(banco);
        bloccata(sessione.modifica(post(SBLOCCO + "/attivita"), null));
        sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": \"" + PASSWORD + "\"}").andExpect(status().isOk());
        sessione.modifica(post(SBLOCCO + "/attivita"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.sbloccate").value(true))
                .andExpect(jsonPath("$.scadenza").isString());
        sessione.modifica(delete(SBLOCCO), null).andExpect(status().isNoContent());
        bloccata(sessione.modifica(post(SBLOCCO + "/attivita"), null));
        diniegoSenzaCorpo(accedi(opt).modifica(post(SBLOCCO + "/attivita"), null));
    }

    @Test
    @DisplayName("Lo sblocco di una sessione non vale per un'altra sessione dello stesso Banco")
    void sbloccoPerSessione() throws Exception {
        Sessione prima = accedi(banco);
        Sessione seconda = accedi(banco);
        prima.modifica(post(SBLOCCO + "/password"), "{\"password\": \"" + PASSWORD + "\"}").andExpect(status().isOk());
        bloccata(seconda.esegui(get(CONFIGURAZIONE)));
    }

    @Test
    @DisplayName("OPT: impostazioni e sblocco restano 403 senza corpo")
    void optSenzaAccesso() throws Exception {
        Sessione sessione = accedi(opt);
        diniegoSenzaCorpo(sessione.esegui(get(CONFIGURAZIONE)));
        diniegoSenzaCorpo(sessione.esegui(get(SBLOCCO)));
        diniegoSenzaCorpo(sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": \"" + PASSWORD + "\"}"));
    }

    @Test
    @DisplayName("Senza sessione: 401 sulle impostazioni e sullo sblocco")
    void senzaSessione() throws Exception {
        TestSecurityContextHolder.clearContext();
        assertEquals(401, mvc.perform(get(CONFIGURAZIONE).accept(MediaType.APPLICATION_JSON)).andReturn()
                .getResponse().getStatus());
        assertEquals(401, mvc.perform(get(SBLOCCO).accept(MediaType.APPLICATION_JSON)).andReturn()
                .getResponse().getStatus());
    }

    @Test
    @DisplayName("Un token CSRF mancante resta un 403 senza il codice dello sblocco")
    void csrfMancante() throws Exception {
        Sessione sessione = accedi(banco);
        MockHttpServletResponse risposta = sessione.esegui(put(CONFIGURAZIONE)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse();
        assertEquals(403, risposta.getStatus());
        assertEquals("", risposta.getContentAsString());
    }

    private static String trova(String pagina, String espressione) {
        var corrispondenza = Pattern.compile(espressione).matcher(pagina);
        assertTrue(corrispondenza.find(), "manca " + espressione);
        return corrispondenza.group();
    }

    private static void bloccata(ResultActions esito) throws Exception {
        esito.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codice").value("IMPOSTAZIONI_BLOCCATE"))
                .andExpect(jsonPath("$.messaggio").isString());
    }

    private static void diniegoSenzaCorpo(ResultActions esito) throws Exception {
        MockHttpServletResponse risposta = esito.andReturn().getResponse();
        assertEquals(403, risposta.getStatus());
        assertTrue(risposta.getContentAsString().isEmpty(), risposta.getContentAsString());
    }

    private Sessione accedi(UUID account) throws Exception {
        String email = jdbc.queryForObject("select email from utenze_account where id = ?", String.class, account);
        Sessione sessione = new Sessione();
        sessione.leggiCsrf();
        sessione.modifica(post("/api/auth/login"),
                "{\"email\": \"" + email + "\", \"password\": \"" + PASSWORD_ACCOUNT + "\"}")
                .andExpect(status().isNoContent());
        sessione.leggiCsrf();
        return sessione;
    }

    private final class Sessione {
        private final MockHttpSession http = new MockHttpSession();
        private String intestazione;
        private String token;

        String id() {
            return http.getId();
        }

        ResultActions esegui(MockHttpServletRequestBuilder richiesta) throws Exception {
            TestSecurityContextHolder.clearContext();
            return mvc.perform(richiesta.session(http).accept(MediaType.APPLICATION_JSON));
        }

        ResultActions modifica(MockHttpServletRequestBuilder richiesta, String json) throws Exception {
            richiesta.header(intestazione, token);
            if (json != null) {
                richiesta.contentType(MediaType.APPLICATION_JSON).content(json);
            }
            return esegui(richiesta);
        }

        void leggiCsrf() throws Exception {
            String corpo = esegui(get("/api/auth/csrf")).andReturn().getResponse().getContentAsString();
            intestazione = JsonPath.read(corpo, "$.headerName");
            token = JsonPath.read(corpo, "$.token");
        }
    }
}
