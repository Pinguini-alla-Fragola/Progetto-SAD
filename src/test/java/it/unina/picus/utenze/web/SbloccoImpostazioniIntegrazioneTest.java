package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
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
import it.unina.picus.shared.SbloccoImpostazioni;

@IntegrazionePostgresql
@TestPropertySource(properties = "picus.utenze.impostazioni-banco.password=" + SbloccoImpostazioniIntegrazioneTest.PASSWORD)
@DisplayName("Sblocco delle impostazioni del Banco a ogni apertura, con la password delle impostazioni")
class SbloccoImpostazioniIntegrazioneTest {

    static final String PASSWORD = "impostazioni-di-prova-42";
    private static final String PASSWORD_ACCOUNT = "account-" + UUID.randomUUID();
    private static final String SBLOCCO = "/api/impostazioni/sblocco";
    private static final String CONFIGURAZIONE = "/api/monitoraggio/configurazione-opt";
    private static final String REGOLE_SCHEDE = "/api/monitoraggio/configurazione-schede";
    private static final String PRIVACY = "/api/richieste/privacy";
    private static final String LETTURA = "/api/comunicazioni/lettura";
    private static final String REGISTRO = "/api/registro/operazioni";
    private static final String PASSKEY = "/api/utenze/passkey";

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
                .andExpect(jsonPath("$.passkey").value(false))
                .andExpect(jsonPath("$.scadenza").doesNotExist())
                .andExpect(jsonPath("$.secondiRimanenti").doesNotExist());
        bloccata(sessione.esegui(get(CONFIGURAZIONE)));
        bloccata(sessione.esegui(get(REGOLE_SCHEDE)));
        bloccata(sessione.esegui(get(PRIVACY)));
        bloccata(sessione.esegui(get(LETTURA)));
        bloccata(sessione.esegui(get(REGISTRO)));
        bloccata(sessione.esegui(get(PASSKEY)));
        bloccata(sessione.modifica(put(CONFIGURAZIONE), "{\"correzioniAbilitate\": true, \"versioneRecord\": 0}"));
        bloccata(sessione.modifica(put(PRIVACY), "{\"oscuramentoAttivo\": false, \"versioneRecord\": 0}"));
        bloccata(sessione.modifica(put(LETTURA), "{\"confermaAllApertura\": true, \"versioneRecord\": 0}"));
    }

    @Test
    @DisplayName("La password giusta dà la chiave dell'apertura e cambia l'identificativo di sessione")
    void passwordGiustaSblocca() throws Exception {
        Sessione sessione = accedi(banco);
        String primaId = sessione.id();
        String chiave = sblocca(sessione);
        assertThat(chiave.length()).isEqualTo(SbloccoImpostazioniBanco.LUNGHEZZA_CHIAVE);
        assertThat(sessione.id()).isNotEqualTo(primaId);

        sessione.usaChiave(chiave);
        sessione.esegui(get(CONFIGURAZIONE)).andExpect(status().isOk());
        sessione.esegui(get(REGOLE_SCHEDE)).andExpect(status().isOk());
        sessione.esegui(get(PRIVACY)).andExpect(status().isOk());
        sessione.esegui(get(LETTURA)).andExpect(status().isOk());
        sessione.esegui(get(REGISTRO)).andExpect(status().isOk());
        sessione.esegui(get(PASSKEY)).andExpect(status().isOk());
        sessione.esegui(get(SBLOCCO)).andExpect(jsonPath("$.sbloccate").value(true));
    }

    @Test
    @DisplayName("Senza la chiave la stessa sessione resta bloccata: ricaricare la pagina chiede un nuovo sblocco")
    void senzaChiaveBloccata() throws Exception {
        Sessione sessione = accedi(banco);
        String chiave = sblocca(sessione);
        bloccata(sessione.esegui(get(CONFIGURAZIONE)));
        sessione.esegui(get(SBLOCCO)).andExpect(jsonPath("$.sbloccate").value(false));
        sessione.usaChiave("A".repeat(SbloccoImpostazioniBanco.LUNGHEZZA_CHIAVE));
        bloccata(sessione.esegui(get(CONFIGURAZIONE)));
        sessione.usaChiave(chiave + chiave);
        bloccata(sessione.esegui(get(CONFIGURAZIONE)));
    }

    @Test
    @DisplayName("Una password sbagliata o vuota resta un errore sul campo e non sblocca")
    void passwordSbagliata() throws Exception {
        Sessione sessione = accedi(banco);
        sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": \"non-e-questa-123\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.password").value(SbloccoImpostazioniController.MESSAGGIO_ERRATA))
                .andExpect(jsonPath("$.chiave").doesNotExist());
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
    @DisplayName("Uscendo la pagina annulla la sua chiave: le impostazioni si richiudono; ripeterlo non è un errore")
    void bloccaRichiude() throws Exception {
        Sessione sessione = accedi(banco);
        sessione.usaChiave(sblocca(sessione));
        sessione.modifica(delete(SBLOCCO), null).andExpect(status().isNoContent());
        bloccata(sessione.esegui(get(CONFIGURAZIONE)));
        sessione.esegui(get(SBLOCCO)).andExpect(jsonPath("$.sbloccate").value(false));
        sessione.modifica(delete(SBLOCCO), null).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("Un nuovo sblocco, per esempio da un'altra scheda, sostituisce la chiave; l'uscita della vecchia non lo chiude")
    void nuovoSbloccoSostituisce() throws Exception {
        Sessione sessione = accedi(banco);
        String prima = sblocca(sessione);
        String seconda = sblocca(sessione);
        sessione.usaChiave(prima);
        bloccata(sessione.esegui(get(CONFIGURAZIONE)));
        sessione.modifica(delete(SBLOCCO), null).andExpect(status().isNoContent());
        sessione.usaChiave(seconda);
        sessione.esegui(get(CONFIGURAZIONE)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("L'annullamento senza token CSRF, da un'OPT o senza sessione non risponde come un blocco riuscito")
    void bloccaNonRiuscito() throws Exception {
        Sessione sessione = accedi(banco);
        sessione.usaChiave(sblocca(sessione));
        assertThat(sessione.esegui(delete(SBLOCCO)).andReturn().getResponse().getStatus()).isEqualTo(403);
        sessione.esegui(get(CONFIGURAZIONE)).andExpect(status().isOk());
        diniegoSenzaCorpo(accedi(opt).modifica(delete(SBLOCCO), null));
        TestSecurityContextHolder.clearContext();
        assertThat(mvc.perform(delete(SBLOCCO).accept(MediaType.APPLICATION_JSON)).andReturn()
                .getResponse().getStatus())
                .isEqualTo(401);
    }

    @Test
    @DisplayName("La pagina arriva sempre bloccata, anche dopo uno sblocco; senza JavaScript il modulo non parte")
    void moduloSenzaJavaScript() throws Exception {
        Sessione sessione = accedi(banco);
        sblocca(sessione);
        TestSecurityContextHolder.clearContext();
        String pagina = mvc.perform(get("/banco/dashboard").session(sessione.http).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String modulo = trova(pagina, "<form[^>]*data-sblocco-form[^>]*>");
        assertThat(modulo).as(modulo).contains("method=\"post\"");
        assertThat(trova(pagina, "<input[^>]*id=\"sblocco-password\"[^>]*>")).matches("(?s).*\\sdisabled[\\s>=].*");
        assertThat(trova(pagina, "<button class=\"btn btn-primary btn-block\" type=\"submit\"[^>]*>Apri le impostazioni"))
                .contains("disabled");
        assertThat(trova(pagina, "<div[^>]*data-impostazioni-contenuto[^>]*>")).contains("hidden");
        assertThat(trova(pagina, "<section[^>]*data-sblocco-impostazioni[^>]*>")).doesNotContain("hidden");
        assertThat(pagina).doesNotContain("Blocca ora");
    }

    @Test
    @DisplayName("Dopo la riapertura dal dispositivo connesso le impostazioni sono di nuovo bloccate (#532)")
    void ripristinoDalDispositivoBloccato() throws Exception {
        Sessione sessione = accedi(banco);
        String chiave = sblocca(sessione);
        jakarta.servlet.http.Cookie dispositivo = sessione.dispositivo;
        assertThat(dispositivo).as("il login ha connesso il dispositivo").isNotNull();
        assertThat(dispositivo.getValue()).isNotEmpty();

        Sessione riaperta = new Sessione();
        riaperta.dispositivo = dispositivo;
        riaperta.usaChiave(chiave);
        riaperta.esegui(get(SBLOCCO)).andExpect(status().isOk()).andExpect(jsonPath("$.sbloccate").value(false));
        bloccata(riaperta.esegui(get(CONFIGURAZIONE)));
        bloccata(riaperta.esegui(get(PASSKEY)));
        assertThat(riaperta.id()).isNotEqualTo(sessione.id());
    }

    @Test
    @DisplayName("La chiave di una sessione non apre un'altra sessione dello stesso Banco")
    void sbloccoPerSessione() throws Exception {
        Sessione prima = accedi(banco);
        Sessione seconda = accedi(banco);
        seconda.usaChiave(sblocca(prima));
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
        assertThat(mvc.perform(get(CONFIGURAZIONE).accept(MediaType.APPLICATION_JSON)).andReturn()
                .getResponse().getStatus())
                .isEqualTo(401);
        assertThat(mvc.perform(get(SBLOCCO).accept(MediaType.APPLICATION_JSON)).andReturn()
                .getResponse().getStatus())
                .isEqualTo(401);
    }

    @Test
    @DisplayName("Un token CSRF mancante resta un 403 senza il codice dello sblocco")
    void csrfMancante() throws Exception {
        Sessione sessione = accedi(banco);
        MockHttpServletResponse risposta = sessione.esegui(put(CONFIGURAZIONE)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse();
        assertThat(risposta.getStatus()).isEqualTo(403);
        assertThat(risposta.getContentAsString()).isEqualTo("");
    }

    private static String trova(String pagina, String espressione) {
        var corrispondenza = Pattern.compile(espressione).matcher(pagina);
        assertThat(corrispondenza.find()).as("manca " + espressione).isTrue();
        return corrispondenza.group();
    }

    private static void bloccata(ResultActions esito) throws Exception {
        esito.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codice").value("IMPOSTAZIONI_BLOCCATE"))
                .andExpect(jsonPath("$.messaggio").isString());
    }

    private static void diniegoSenzaCorpo(ResultActions esito) throws Exception {
        MockHttpServletResponse risposta = esito.andReturn().getResponse();
        assertThat(risposta.getStatus()).isEqualTo(403);
        assertThat(risposta.getContentAsString()).as(risposta.getContentAsString()).isEmpty();
    }

    /** Sblocca con la password delle impostazioni e restituisce la chiave dell'apertura. */
    private static String sblocca(Sessione sessione) throws Exception {
        String corpo = sessione.modifica(post(SBLOCCO + "/password"), "{\"password\": \"" + PASSWORD + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sbloccate").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(corpo, "$.chiave");
    }

    private Sessione accedi(UUID account) throws Exception {
        String email = jdbc.queryForObject("select email from utenze_account where id = ?", String.class, account);
        Sessione sessione = new Sessione();
        sessione.leggiCsrf();
        var esito = sessione.modifica(post("/api/auth/login"),
                "{\"email\": \"" + email + "\", \"password\": \"" + PASSWORD_ACCOUNT + "\"}")
                .andExpect(status().isNoContent()).andReturn();
        sessione.dispositivo = esito.getResponse().getCookie(RestaConnessoFilter.COOKIE);
        sessione.leggiCsrf();
        return sessione;
    }

    private final class Sessione {
        private final MockHttpSession http = new MockHttpSession();
        /** Cookie del dispositivo connesso, se l'accesso lo ha chiesto. */
        private jakarta.servlet.http.Cookie dispositivo;
        private String intestazione;
        private String token;
        private String chiave;

        String id() {
            return http.getId();
        }

        /** La chiave che la pagina manda con le richieste seguenti, come fa dopo uno sblocco. */
        void usaChiave(String nuova) {
            chiave = nuova;
        }

        ResultActions esegui(MockHttpServletRequestBuilder richiesta) throws Exception {
            TestSecurityContextHolder.clearContext();
            if (chiave != null) {
                richiesta.header(SbloccoImpostazioni.INTESTAZIONE, chiave);
            }
            if (dispositivo != null) {
                richiesta.cookie(dispositivo);
            }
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
