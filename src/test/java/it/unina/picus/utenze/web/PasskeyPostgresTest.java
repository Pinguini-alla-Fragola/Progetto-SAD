package it.unina.picus.utenze.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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

/*
Registrazione e accesso con passkey (#316) con la catena di sicurezza reale, PostgreSQL reale e un autenticatore
software (AutenticatorePasskeyDiProva). Copre il percorso riuscito, i flag di backup salvati e aggiornati, e gli
input malformati che devono dare 400, 401 o 413, mai 500.
*/
@DisplayName("Passkey su PostgreSQL con autenticatore software (#316)")
class PasskeyPostgresTest extends IntegrazionePostgresBase {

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

    @Test
    @DisplayName("Registrazione e accesso riusciti: sessione aperta, uso e flag di backup registrati")
    void registrazioneEAccesso() throws Exception {
        UUID account = nuovoAccount();
        MockHttpSession sessione = accediConPassword(email(account));
        var autenticatore = new AutenticatorePasskeyDiProva().conBackup(true, false);

        MvcResult registrata = registra(sessione, autenticatore);

        assertEquals(201, registrata.getResponse().getStatus());
        assertEquals(Boolean.TRUE, flag("backup_idoneo", account));
        assertEquals(Boolean.FALSE, flag("backup_attivo", account));
        assertNull(jdbc.queryForObject("select ultimo_uso_il from utenze_passkey where account_id = ?",
                java.sql.Timestamp.class, account));

        autenticatore.conBackup(true, true);
        MvcResult accesso = accediConPasskey(autenticatore, null);

        assertEquals(204, accesso.getResponse().getStatus());
        MockHttpSession nuova = (MockHttpSession) accesso.getRequest().getSession(false);
        assertNotNull(nuova);
        assertNotNull(nuova.getAttribute(SPRING_SECURITY_CONTEXT_KEY));
        assertEquals(200, mvc.perform(get("/api/utenze/passkey").session(nuova)).andReturn()
                .getResponse().getStatus());
        assertNotNull(jdbc.queryForObject("select ultimo_uso_il from utenze_passkey where account_id = ?",
                java.sql.Timestamp.class, account));
        assertEquals(Boolean.TRUE, flag("backup_attivo", account));
        assertEquals(Boolean.TRUE, flag("backup_idoneo", account));
    }

    @Test
    @DisplayName("Firma non leggibile (casuale o vuota): 401 generico, mai 500")
    void firmaNonLeggibile() throws Exception {
        UUID account = nuovoAccount();
        var autenticatore = new AutenticatorePasskeyDiProva();
        assertEquals(201, registra(accediConPassword(email(account)), autenticatore).getResponse().getStatus());

        byte[] casuale = new byte[10];
        new java.security.SecureRandom().nextBytes(casuale);
        for (byte[] firma : new byte[][] { casuale, new byte[0] }) {
            MvcResult esito = accediConPasskey(autenticatore, firma);
            assertEquals(401, esito.getResponse().getStatus());
            assertFalse(autenticata(esito));
        }
        // dopo i rifiuti la passkey resta valida
        assertEquals(204, accediConPasskey(autenticatore, null).getResponse().getStatus());
    }

    @Test
    @DisplayName("Registrazione senza dati della credenziale: 400, nessuna passkey salvata")
    void registrazioneSenzaDatiDellaCredenziale() throws Exception {
        UUID account = nuovoAccount();
        MvcResult esito = registra(accediConPassword(email(account)),
                new AutenticatorePasskeyDiProva().senzaDatiCredenziale());

        assertEquals(400, esito.getResponse().getStatus());
        assertEquals(0, conta(account));
    }

    @Test
    @DisplayName("Cerimonia da un frame di altra origine: registrazione 400, accesso 401")
    void contestoNonDiPrimoLivello() throws Exception {
        UUID account = nuovoAccount();
        MvcResult registrazione = registra(accediConPassword(email(account)),
                new AutenticatorePasskeyDiProva().daFrameDiAltraOrigine());
        assertEquals(400, registrazione.getResponse().getStatus());
        assertEquals(0, conta(account));

        var autenticatore = new AutenticatorePasskeyDiProva();
        assertEquals(201, registra(accediConPassword(email(account)), autenticatore).getResponse().getStatus());
        autenticatore.daFrameDiAltraOrigine();
        MvcResult accesso = accediConPasskey(autenticatore, null);
        assertEquals(401, accesso.getResponse().getStatus());
        assertFalse(autenticata(accesso));
    }

    @Test
    @DisplayName("Corpo oltre il limite: 413 prima della deserializzazione")
    void corpoTroppoGrande() throws Exception {
        String corpo = "{\"credenziale\":{\"x\":\"" + "a".repeat(40_000) + "\"}}";

        MvcResult esito = mvc.perform(post("/api/auth/passkey/accesso").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(corpo)).andReturn();

        assertEquals(413, esito.getResponse().getStatus());
    }

    // supporto

    private MvcResult registra(MockHttpSession sessione, AutenticatorePasskeyDiProva autenticatore)
            throws Exception {
        MvcResult opzioni = mvc.perform(post("/api/utenze/passkey/registrazione/opzioni").with(csrf())
                .session(sessione).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"" + PASSWORD + "\",\"etichetta\":\"Telefono\"}")).andReturn();
        assertEquals(200, opzioni.getResponse().getStatus());
        String corpo = autenticatore.registra(opzioni.getResponse().getContentAsString());
        return mvc.perform(post("/api/utenze/passkey/registrazione/conferma").with(csrf()).session(sessione)
                .contentType(MediaType.APPLICATION_JSON).content(corpo)).andReturn();
    }

    private MvcResult accediConPasskey(AutenticatorePasskeyDiProva autenticatore, byte[] firma) throws Exception {
        MockHttpSession sessione = new MockHttpSession();
        MvcResult opzioni = mvc.perform(post("/api/auth/passkey/opzioni").with(csrf()).session(sessione))
                .andReturn();
        assertEquals(200, opzioni.getResponse().getStatus());
        String corpo = autenticatore.accesso(opzioni.getResponse().getContentAsString(), firma);
        return mvc.perform(post("/api/auth/passkey/accesso").with(csrf()).session(sessione)
                .contentType(MediaType.APPLICATION_JSON).content(corpo)).andReturn();
    }

    private MockHttpSession accediConPassword(String email) throws Exception {
        MvcResult esito = mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn();
        assertEquals(204, esito.getResponse().getStatus());
        return (MockHttpSession) esito.getRequest().getSession(false);
    }

    private UUID nuovoAccount() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, ?, ?)
                """, id, email(id), BCRYPT_VELOCE.encode(PASSWORD), "Account di prova", "OPT", "ATTIVO");
        return id;
    }

    private static String email(UUID id) {
        return "p-" + id + "@picus.test";
    }

    private Boolean flag(String colonna, UUID account) {
        return jdbc.queryForObject("select " + colonna + " from utenze_passkey where account_id = ?",
                Boolean.class, account);
    }

    private int conta(UUID account) {
        return jdbc.queryForObject("select count(*) from utenze_passkey where account_id = ?", Integer.class,
                account);
    }

    private static boolean autenticata(MvcResult esito) {
        MockHttpSession sessione = (MockHttpSession) esito.getRequest().getSession(false);
        return sessione != null && !sessione.isInvalid()
                && sessione.getAttribute(SPRING_SECURITY_CONTEXT_KEY) != null;
    }
}
