package it.unina.picus.registro.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.SbloccoImpostazioni;

/**
 * Supporto dei test della #376: sessioni HTTP con il login reale e lettura del registro come la fa la pagina del
 * Banco.
 *
 * Ogni sessione chiede il token CSRF, accede con POST /api/auth/login e presenta sessione e token a ogni chiamata,
 * di qualunque metodo. L'identità arriva solo dalla sessione, mai da un utente simulato: così il filtro del registro
 * vede le richieste come in produzione. La password è generata a ogni esecuzione e il suo hash è calcolato una sola
 * volta con l'encoder dell'applicazione.
 */
final class ClientRegistro {

    /** Voci del registro, a pagine. */
    static final String VOCI = "/api/registro/operazioni";
    /** Scelte dei filtri e periodo di conservazione. */
    static final String CATALOGO = "/api/registro/catalogo";
    /** Login JSON pubblico. */
    static final String LOGIN = "/api/auth/login";

    private static final String PASSWORD = "registro-" + UUID.randomUUID();
    private static String hashCondiviso;

    private final MockMvc mvc;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;

    ClientRegistro(MockMvc mvc, JdbcTemplate jdbc, PasswordEncoder encoder) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.encoder = encoder;
    }

    /** @return password valida di ogni account fatto accedere da questo client */
    static String password() {
        return PASSWORD;
    }

    /**
     * Corpo di un login con un'email sintetica sempre diversa e senza account. Il limitatore degli accessi conta i
     * fallimenti per email digitata: con un'email nuova a ogni tentativo un login fallito che serve solo a produrre
     * una voce non incontra mai il limite di 5 tentativi.
     *
     * @return corpo JSON del login
     */
    static String loginSenzaAccount() {
        return "{\"email\": \"assente-" + UUID.randomUUID() + "@picus.test\", \"password\": \"non-valida-123\"}";
    }

    /**
     * Email di accesso dell'account.
     *
     * @param account identificativo dell'account
     * @return email salvata
     */
    String email(UUID account) {
        return jdbc.queryForObject("select email from utenze_account where id = ?", String.class, account);
    }

    /**
     * Nuova sessione autenticata con il login reale.
     *
     * @param account account che accede
     * @return sessione con il token CSRF aggiornato dopo il login
     * @throws Exception se il login non risponde 204
     */
    Sessione accedi(UUID account) throws Exception {
        jdbc.update("update utenze_account set password_hash = ? where id = ?", hash(encoder), account);
        Sessione sessione = anonima();
        sessione.json(post(LOGIN), "{\"email\": \"" + email(account) + "\", \"password\": \"" + PASSWORD + "\"}")
            .andExpect(status().isNoContent());
        sessione.leggiCsrf();
        return sessione;
    }

    /**
     * Sessione senza login, con il proprio token CSRF.
     *
     * @return sessione anonima
     * @throws Exception se il token non si legge
     */
    Sessione anonima() throws Exception {
        Sessione sessione = new Sessione();
        sessione.leggiCsrf();
        return sessione;
    }

    private static synchronized String hash(PasswordEncoder encoder) {
        if (hashCondiviso == null) {
            hashCondiviso = encoder.encode(PASSWORD);
        }
        return hashCondiviso;
    }

    /** Sessione HTTP con il proprio token CSRF, mandato con ogni richiesta. */
    final class Sessione {

        private final MockHttpSession http = new MockHttpSession();
        private String intestazione;
        private String token;
        private String chiave;

        /**
         * Esegue la richiesta con la sessione e il token CSRF.
         *
         * @param richiesta richiesta di qualunque metodo
         * @return risposta
         * @throws Exception errore di MockMvc
         */
        ResultActions esegui(MockHttpServletRequestBuilder richiesta) throws Exception {
            TestSecurityContextHolder.clearContext();
            if (intestazione != null) {
                richiesta.header(intestazione, token);
            }
            if (chiave != null) {
                richiesta.header(SbloccoImpostazioni.INTESTAZIONE, chiave);
            }
            return mvc.perform(richiesta.session(http));
        }

        /**
         * Chiave dello sblocco delle impostazioni da mandare con le richieste successive, come fa la pagina del
         * Banco dopo aver confermato la password delle impostazioni.
         *
         * @param chiave chiave dell'apertura; null per non mandarne
         */
        void usaChiave(String chiave) {
            this.chiave = chiave;
        }

        /**
         * Esegue la richiesta con un corpo JSON.
         *
         * @param richiesta richiesta da completare
         * @param json corpo JSON
         * @return risposta
         * @throws Exception errore di MockMvc
         */
        ResultActions json(MockHttpServletRequestBuilder richiesta, String json) throws Exception {
            return esegui(richiesta.contentType(MediaType.APPLICATION_JSON).content(json));
        }

        /**
         * Legge una pagina del registro come la pagina del Banco.
         *
         * @param parametri parametri della consultazione nella forma della query string; vuoto per nessun filtro
         * @return pagina letta
         * @throws Exception se la risposta non è 200
         */
        PaginaLetta registro(String parametri) throws Exception {
            String corpo = esegui(get(parametri.isEmpty() ? VOCI : VOCI + "?" + parametri)
                .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            return PaginaLetta.da(corpo);
        }

        private void leggiCsrf() throws Exception {
            String corpo = esegui(get("/api/auth/csrf")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            intestazione = JsonPath.read(corpo, "$.headerName");
            token = JsonPath.read(corpo, "$.token");
        }
    }

    /**
     * Pagina del registro letta dall'API.
     *
     * @param voci voci della pagina, nell'ordine ricevuto
     * @param pagina numero della pagina
     * @param dimensione voci per pagina
     * @param totale voci che rispettano i filtri
     * @param json corpo completo della risposta
     */
    record PaginaLetta(List<VoceLetta> voci, int pagina, int dimensione, long totale, String json) {

        static PaginaLetta da(String json) {
            List<Map<String, Object>> elementi = JsonPath.read(json, "$.elementi");
            Number totale = JsonPath.read(json, "$.totale");
            return new PaginaLetta(elementi.stream().map(VoceLetta::da).toList(), JsonPath.read(json, "$.pagina"),
                JsonPath.read(json, "$.dimensione"), totale.longValue(), json);
        }

        /** @return voce più recente della pagina */
        VoceLetta prima() {
            return voci.getFirst();
        }
    }

    /**
     * Voce del registro come la riceve la pagina del Banco.
     *
     * @param id identificativo progressivo
     * @param istante istante dell'operazione
     * @param operazione codice dell'operazione
     * @param etichettaOperazione nome dell'operazione
     * @param esito codice dell'esito
     * @param etichettaEsito nome dell'esito
     * @param accountId account; null se non noto
     * @param nomeAccount nome dell'account; null se non noto
     * @param ruolo codice del ruolo; null se non noto
     * @param etichettaRuolo nome del ruolo; null se non noto
     * @param indirizzoIp indirizzo del client; null se non disponibile
     * @param risorsa identificativo della risorsa; null se non indicato
     */
    record VoceLetta(long id, Instant istante, String operazione, String etichettaOperazione, String esito,
                     String etichettaEsito, UUID accountId, String nomeAccount, String ruolo, String etichettaRuolo,
                     String indirizzoIp, String risorsa) {

        @SuppressWarnings("unchecked")
        static VoceLetta da(Map<String, Object> voce) {
            Map<String, Object> account = (Map<String, Object>) voce.get("account");
            return new VoceLetta(((Number) voce.get("id")).longValue(), Instant.parse((String) voce.get("istante")),
                (String) voce.get("operazione"), (String) voce.get("etichettaOperazione"),
                (String) voce.get("esito"), (String) voce.get("etichettaEsito"),
                account == null ? null : UUID.fromString((String) account.get("id")),
                account == null ? null : (String) account.get("nome"), (String) voce.get("ruolo"),
                (String) voce.get("etichettaRuolo"), (String) voce.get("indirizzoIp"),
                (String) voce.get("risorsa"));
        }
    }
}
