package it.unina.picus.utenze.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.json.JsonMapper;

/**
 * Client HTTP dei test delle passkey (#318): esegue le cerimonie WebAuthn contro gli endpoint reali della PR
 * #349 con la catena di Spring Security attiva, come farebbe il browser, e prepara account sintetici su
 * PostgreSQL. La parte del dispositivo la fa {@link AutenticatoreVirtuale}.
 * Contratto usato (PR #349, sezione «Contratto API per #317 e #318»): tutte le POST portano il token CSRF;
 * l'accesso con passkey rigenera la sessione come il login con password.
 */
final class ClientPasskey {

    static final String OPZIONI_ACCESSO = "/api/auth/passkey/opzioni";
    static final String ACCESSO = "/api/auth/passkey/accesso";
    static final String ELENCO = "/api/utenze/passkey";
    static final String OPZIONI_REGISTRAZIONE = "/api/utenze/passkey/registrazione/opzioni";
    static final String CONFERMA_REGISTRAZIONE = "/api/utenze/passkey/registrazione/conferma";
    static final String RIMOZIONE = "/api/utenze/passkey/{id}/rimozione";
    static final String NOME = "/api/utenze/passkey/{id}/etichetta";

    /** Password sintetica degli account di prova. */
    static final String PASSWORD = "Password-di-prova-1";

    /** Testo unico di ogni accesso con passkey negato, scritto qui e non letto dal codice di produzione. */
    static final String MESSAGGIO_ACCESSO_NEGATO =
        "Accesso con passkey non riuscito. Riprova oppure accedi con email e password.";
    static final String MESSAGGIO_PASSWORD_ERRATA = "La password non è corretta.";
    static final String MESSAGGIO_REGISTRAZIONE_NON_RIUSCITA = "La passkey non è stata registrata. Riprova.";
    static final String MESSAGGIO_SFIDA_NON_VALIDA = "La verifica è scaduta oppure non è valida. Ricomincia da capo.";
    static final String MESSAGGIO_NON_TROVATA = "Passkey non trovata.";
    static final String MESSAGGIO_NOME_MANCANTE = "Dai un nome alla passkey, così la riconosci dopo.";
    static final String MESSAGGIO_TROPPO_GRANDE = "La richiesta è troppo grande.";
    /** Errori di formato della richiesta, prima di qualsiasi verifica della passkey. */
    static final String MESSAGGIO_FORMATO_NON_VALIDO = "Formato dei dati non valido";
    static final String MESSAGGIO_CREDENZIALE_NON_OGGETTO = "Invia la risposta del dispositivo come oggetto JSON";

    /** Dashboard reali dei tre ruoli (#108). */
    static final Map<String, String> AREE = Map.of(
        "BANCO", "/banco/dashboard", "OPT", "/opt/dashboard", "OPERATORE", "/operatore/dashboard");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Account sintetico.
     *
     * @param id identificativo
     * @param email email unica del test
     * @param ruolo ruolo persistito
     */
    record Account(UUID id, String email, String ruolo) {}

    private final MockMvc mvc;
    private final JdbcTemplate jdbc;
    private final String hashPassword;
    private final String origine;

    ClientPasskey(MockMvc mvc, JdbcTemplate jdbc, String hashPassword, String origine) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.hashPassword = hashPassword;
        this.origine = origine;
    }

    /** @return nuovo autenticatore virtuale per l'origine dell'applicazione */
    AutenticatoreVirtuale nuovoAutenticatore() {
        return new AutenticatoreVirtuale(origine);
    }

    // ------------------------------------------------------------------ account e login con password

    /** Account attivo; una OPT ha anche il profilo con un codice fiscale sintetico, come dopo la V17. */
    Account nuovoAccount(String ruolo) {
        UUID id = UUID.randomUUID();
        String email = "pk-" + id + "@picus.test";
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, ?, 'ATTIVO')
                """, id, email, hashPassword, "Account di prova passkey", ruolo);
        if ("OPT".equals(ruolo)) {
            jdbc.update("""
                    insert into utenze_profili_opt (account_id, codice_struttura, comune_codice, codice_fiscale)
                    values (?, ?, 'napoli', ?)
                    """, id, "PK-" + id.toString().replace("-", "").substring(0, 26),
                IntegrazionePostgresBase.codiceFiscaleDiProva());
        }
        return new Account(id, email, ruolo);
    }

    /** Revoca diretta dello stato, senza il servizio del Banco: le passkey restano nel database. */
    void revocaStato(Account account) {
        jdbc.update("update utenze_account set stato = 'REVOCATO' where id = ?", account.id());
    }

    /** Login JSON con email e password nella sessione indicata, o in una nuova se {@code null}. */
    MvcResult loginConPassword(String email, String password, MockHttpSession sessione) throws Exception {
        MockHttpServletRequestBuilder richiesta = post("/api/auth/login").with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("email", email, "password", password)));
        if (sessione != null) {
            richiesta.session(sessione);
        }
        return mvc.perform(richiesta).andReturn();
    }

    /** Sessione aperta con email e password, con esito 204 atteso. */
    MockHttpSession accediConPassword(Account account) throws Exception {
        MvcResult esito = loginConPassword(account.email(), PASSWORD, null);
        assertEquals(204, esito.getResponse().getStatus(), "le credenziali di prova devono essere accettate");
        return sessione(esito);
    }

    // ------------------------------------------------------------------ registrazione

    MvcResult opzioniRegistrazione(MockHttpSession sessione, String password, String etichetta) throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("password", password);
        if (etichetta != null) {
            corpo.put("etichetta", etichetta);
        }
        return mvc.perform(post(OPZIONI_REGISTRAZIONE).session(sessione).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(json(corpo))).andReturn();
    }

    /** Opzioni di registrazione con la password giusta, con esito 200 atteso. */
    String opzioniRegistrazione(MockHttpSession sessione, String etichetta) throws Exception {
        MvcResult esito = opzioniRegistrazione(sessione, PASSWORD, etichetta);
        assertEquals(200, esito.getResponse().getStatus(), "la password giusta avvia la registrazione");
        return esito.getResponse().getContentAsString();
    }

    MvcResult confermaRegistrazione(MockHttpSession sessione, String corpo) throws Exception {
        return mvc.perform(post(CONFERMA_REGISTRAZIONE).session(sessione).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(corpo)).andReturn();
    }

    /**
     * Registrazione completa: opzioni, cerimonia del dispositivo e conferma con esito 201.
     *
     * @return identificativo della passkey restituito dal server
     */
    String registra(MockHttpSession sessione, AutenticatoreVirtuale autenticatore, String etichetta)
        throws Exception {
        MvcResult conferma = confermaRegistrazione(sessione, autenticatore.crea(opzioniRegistrazione(sessione, etichetta)));
        assertEquals(201, conferma.getResponse().getStatus(), "la registrazione deve riuscire");
        return JsonPath.read(conferma.getResponse().getContentAsString(), "$.id");
    }

    // ------------------------------------------------------------------ accesso

    MvcResult opzioniAccesso(MockHttpSession sessione) throws Exception {
        return mvc.perform(post(OPZIONI_ACCESSO).session(sessione).with(csrf())).andReturn();
    }

    /** Opzioni di accesso nella sessione indicata, con esito 200 atteso. */
    String opzioniAccessoValide(MockHttpSession sessione) throws Exception {
        MvcResult esito = opzioniAccesso(sessione);
        assertEquals(200, esito.getResponse().getStatus(), "le opzioni di accesso sono pubbliche");
        return esito.getResponse().getContentAsString();
    }

    MvcResult accedi(MockHttpSession sessione, String corpo) throws Exception {
        return mvc.perform(post(ACCESSO).session(sessione).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(corpo)).andReturn();
    }

    /** Cerimonia completa di accesso da una nuova sessione anonima. */
    MvcResult accediConPasskey(AutenticatoreVirtuale autenticatore) throws Exception {
        MockHttpSession anonima = new MockHttpSession();
        return accedi(anonima, autenticatore.firma(opzioniAccessoValide(anonima)));
    }

    /** Sessione aperta con la passkey, con esito 204 atteso. */
    MockHttpSession sessioneConPasskey(AutenticatoreVirtuale autenticatore) throws Exception {
        MvcResult esito = accediConPasskey(autenticatore);
        assertEquals(204, esito.getResponse().getStatus(), "la passkey registrata deve aprire una sessione");
        MockHttpSession sessione = sessione(esito);
        assertNotNull(sessione);
        return sessione;
    }

    // ------------------------------------------------------------------ elenco e rimozione

    MvcResult elenco(MockHttpSession sessione) throws Exception {
        return mvc.perform(get(ELENCO).session(sessione).accept(MediaType.APPLICATION_JSON)).andReturn();
    }

    MvcResult rimuovi(MockHttpSession sessione, String id, String password) throws Exception {
        return mvc.perform(post(RIMOZIONE, id).session(sessione).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("password", password)))).andReturn();
    }

    MvcResult rinomina(MockHttpSession sessione, String id, String etichetta) throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("etichetta", etichetta);
        return mvc.perform(put(NOME, id).session(sessione).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(json(corpo))).andReturn();
    }

    /** Stato HTTP di una GET con la sessione indicata. */
    int statoDi(String percorso, MockHttpSession sessione) throws Exception {
        return mvc.perform(get(percorso).session(sessione)).andReturn().getResponse().getStatus();
    }

    // ------------------------------------------------------------------ database

    long passkeyDi(Account account) {
        return jdbc.queryForObject("select count(*) from utenze_passkey where account_id = ?", Long.class, account.id());
    }

    /** Contatore delle firme e ultimo uso salvati per la credenziale, come testo confrontabile. */
    String usoSalvato(AutenticatoreVirtuale autenticatore) {
        return jdbc.queryForObject("select contatore_firme || '|' || coalesce(ultimo_uso_il::text, '-') "
            + "from utenze_passkey where credential_id = ?", String.class, autenticatore.credentialId());
    }

    // ------------------------------------------------------------------ verifiche

    /**
     * Accesso con passkey negato: {@code 401} con il solo messaggio generico, uguale per ogni causa, e nessuna
     * sessione autenticata.
     */
    static void assertAccessoNegato(MvcResult esito) throws Exception {
        assertEquals(401, esito.getResponse().getStatus(), "accesso con passkey negato");
        assertErrore(esito, "UNAUTHORIZED", MESSAGGIO_ACCESSO_NEGATO, Map.of());
        assertFalse(autenticata(sessione(esito)), "nessuna sessione autenticata dopo un accesso negato");
    }

    /** Corpo di errore delle API: soli campi pubblici, con valori esatti. */
    static void assertErrore(MvcResult esito, String codice, String messaggio, Map<String, String> campi)
        throws Exception {
        String corpo = esito.getResponse().getContentAsString();
        Map<String, Object> errore = JsonPath.read(corpo, "$");
        assertEquals(Set.of("codice", "messaggio", "campi"), errore.keySet(), "solo i campi pubblici: " + corpo);
        assertEquals(codice, errore.get("codice"));
        assertEquals(messaggio, errore.get("messaggio"));
        assertEquals(campi, errore.get("campi"));
    }

    static MockHttpSession sessione(MvcResult esito) {
        return (MockHttpSession) esito.getRequest().getSession(false);
    }

    static boolean autenticata(MockHttpSession sessione) {
        return sessione != null && !sessione.isInvalid()
            && sessione.getAttribute(SPRING_SECURITY_CONTEXT_KEY) != null;
    }

    static String json(Object valore) {
        return JSON.writeValueAsString(valore);
    }
}
