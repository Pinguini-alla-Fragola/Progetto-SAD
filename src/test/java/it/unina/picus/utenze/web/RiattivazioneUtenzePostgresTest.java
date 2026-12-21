package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.EsitoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.RiattivazioneUtenze;

/** Il Banco riattiva OPT e operatori revocati (#410), con conservazione dei dati (#42), su PostgreSQL. */
@IntegrazionePostgresql
@DisplayName("Riattivazione di OPT e operatori su PostgreSQL (#410)")
class RiattivazioneUtenzePostgresTest {

    /** Banco che crea gli account: esiste nel database, perché l'account ne registra l'autore. */
    private IdentitaAutenticata attoreBanco;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private LimitatoreAccessi limitatore;
    @Autowired
    private RiattivazioneUtenze riattivazione;
    @Autowired
    private RegistrazioneOptService registrazione;
    @Autowired
    private AttivazioneUtenzaService attivazione;
    @Autowired
    private UtenzeApi utenze;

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
        attoreBanco = new IdentitaAutenticata(new DatiSintetici(jdbc).banco("Banco di prova"), RuoloUtente.BANCO);
    }

    @Test
    @DisplayName("OPT riattivata entro cinque anni: stessa utenza, profilo ritrovato, nuovo accesso con la password di prima")
    void optEntroLaConservazione() throws Exception {
        String email = AccountConAccesso.email("opt");
        UUID opt = optConProfilo(email);
        MockHttpSession primaDellaRevoca = account.accedi(email);
        revoca("opt", opt);
        assertThat(jdbc.queryForObject("select revocato_il from utenze_account where id = ?", java.sql.Timestamp.class, opt))
                .isNotNull();

        riattiva("opt", opt).andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value(opt.toString()))
                .andExpect(jsonPath("$.stato").value("ATTIVO"))
                .andExpect(jsonPath("$.profilo").value("CONSERVATO"))
                .andExpect(jsonPath("$.invitoInviato").value(false));

        assertThat(account.statoDi(opt)).isEqualTo("ATTIVO");
        assertThat(profilo(opt)).containsEntry("sede_indirizzo", "Via Toledo 156")
                .containsEntry("referente_nome", "Maria").containsEntry("referente_cognome", "Rossi");
        assertThat(fotoPresente(opt)).isTrue();
        assertThat(jdbc.queryForObject("select revocato_il from utenze_account where id = ?", java.sql.Timestamp.class, opt))
                .isNull();
        assertThat(datiScadutiFinoA(opt)).isNull();
        mvc.perform(get("/api/opt/profilo").session(primaDellaRevoca).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/opt/profilo").session(account.accedi(email)).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Maria"));
    }

    @Test
    @DisplayName("OPT riattivata dopo cinque anni: sede, foto e referente scaduti non riappaiono, i dati del Banco restano")
    void optOltreLaConservazione() throws Exception {
        UUID opt = optConProfilo(AccountConAccesso.email("scaduta"));
        String codice = (String) profilo(opt).get("codice_struttura");
        revoca("opt", opt);
        revocatoDa(opt, 4);
        fotoPerIlBanco(opt).andExpect(status().isOk());
        revocatoDa(opt, 6);
        fotoPerIlBanco(opt).andExpect(status().isNotFound());

        riattiva("opt", opt).andExpect(status().isOk())
                .andExpect(jsonPath("$.profilo").value("SVUOTATO"))
                .andExpect(jsonPath("$.messaggio").value(org.hamcrest.Matchers.containsString("conservazione")));

        assertThat(profilo(opt)).containsEntry("codice_struttura", codice).containsEntry("comune_codice", "napoli")
                .containsEntry("sede_indirizzo", null).containsEntry("sede_latitudine", null)
                .containsEntry("foto_versione", null)
                .containsEntry("referente_nome", null).containsEntry("referente_cognome", null);
        assertThat(fotoPresente(opt)).isFalse();
        Instant limite = datiScadutiFinoA(opt);
        assertThat(limite).isNotNull();
        assertThat(utenze.datiScadutiFinoA(Instant.now())).containsEntry(opt, limite);
    }

    @Test
    @DisplayName("Dati scaduti per gli altri moduli: tutti per chi è revocato da cinque anni, quelli di prima per chi è tornato")
    void datiScadutiFinoA() throws Exception {
        UUID scaduta = optConProfilo(AccountConAccesso.email("scaduta"));
        UUID recente = optConProfilo(AccountConAccesso.email("recente"));
        UUID attiva = optConProfilo(AccountConAccesso.email("attiva"));
        UUID operatore = account.operatore(AccountConAccesso.email("tornato"));
        revoca("opt", scaduta);
        revoca("opt", recente);
        revoca("operatori", operatore);
        revocatoDa(scaduta, 6);
        revocatoDa(recente, 4);
        revocatoDa(operatore, 6);
        riattiva("operatori", operatore).andExpect(status().isOk());
        Instant ritorno = datiScadutiFinoA(operatore);
        Instant ora = Instant.now();

        assertThat(utenze.datiScadutiFinoA(ora)).containsEntry(scaduta, ora).containsEntry(operatore, ritorno)
                .doesNotContainKeys(recente, attiva);
        assertThat(ritorno).isBefore(ora);
        revoca("operatori", operatore);
        assertThat(utenze.datiScadutiFinoA(ora)).containsEntry(operatore, ritorno);
    }

    @Test
    @DisplayName("OPT revocata prima di attivarsi: torna in attesa, il vecchio link resta annullato e ne parte uno nuovo")
    void optMaiAttivata() throws Exception {
        String codice = "OPT-RI-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        EsitoRegistrazioneOpt registrata = registrazione.registraOpt(attoreBanco, new ComandoRegistrazioneOpt(
                codice, "OPT in attesa", "napoli", AccountConAccesso.email("attesa")));
        revoca("opt", registrata.accountId());

        riattiva("opt", registrata.accountId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("IN_ATTESA_DI_ATTIVAZIONE"))
                .andExpect(jsonPath("$.messaggio").value(org.hamcrest.Matchers.containsString("Nuovo link di attivazione")));

        assertThat(attivazione.daAttivare(registrata.datiInvio().tokenInChiaro()).isPresent()).isFalse();
        assertThat(jdbc.queryForObject("""
                select count(*) from utenze_token_attivazione
                where account_id = ? and usato_il is null and scadenza > now()
                """, Integer.class, registrata.accountId())).isEqualTo(1);
    }

    @Test
    @DisplayName("Operatore riattivato: entra con un nuovo accesso; la rotta delle OPT non lo riattiva")
    void operatore() throws Exception {
        String email = AccountConAccesso.email("operatore");
        UUID operatore = account.operatore(email);
        revoca("operatori", operatore);

        riattiva("opt", operatore).andExpect(status().isConflict());
        riattiva("operatori", operatore).andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("ATTIVO"))
                .andExpect(jsonPath("$.messaggio").value(org.hamcrest.Matchers.startsWith("Operatore riattivato.")));

        assertThat(account.statoAccesso(email)).isEqualTo(204);
    }

    @Test
    @DisplayName("Operatore riattivato entro cinque anni: ritrova i comuni di lavoro che aveva indicato")
    void operatoreEntroLaConservazione() throws Exception {
        UUID operatore = account.operatore(AccountConAccesso.email("recente"));
        new DatiSintetici(jdbc).comuniDiLavoro(operatore, "portici", "pozzuoli");
        revoca("operatori", operatore);
        revocatoDa(operatore, 4);

        riattiva("operatori", operatore).andExpect(status().isOk())
                .andExpect(jsonPath("$.profilo").value("CONSERVATO"))
                .andExpect(jsonPath("$.messaggio").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("conservazione"))));

        assertThat(comuniDiLavoro(operatore)).containsExactlyInAnyOrder("portici", "pozzuoli");
    }

    @Test
    @DisplayName("Operatore riattivato dopo cinque anni: i comuni di lavoro scaduti non riappaiono e ne indica di nuovi")
    void operatoreOltreLaConservazione() throws Exception {
        String email = AccountConAccesso.email("scaduto");
        UUID operatore = account.operatore(email);
        new DatiSintetici(jdbc).comuniDiLavoro(operatore, "portici", "pozzuoli");
        revoca("operatori", operatore);
        revocatoDa(operatore, 6);

        riattiva("operatori", operatore).andExpect(status().isOk())
                .andExpect(jsonPath("$.profilo").value("SVUOTATO"))
                .andExpect(jsonPath("$.messaggio").value(org.hamcrest.Matchers.endsWith(
                        "Il periodo di conservazione era finito: l'operatore riparte dal solo comune scelto dal Banco.")));

        assertThat(comuniDiLavoro(operatore)).isEmpty();
        assertThat(jdbc.queryForObject("select comune_codice from utenze_profili_operatore where account_id = ?",
                String.class, operatore)).as("il comune scelto dal Banco resta").isEqualTo("napoli");
        MockHttpSession sessione = account.accedi(email);
        mvc.perform(get("/api/operatore/profilo").session(sessione).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.altriComuni").isEmpty());
        mvc.perform(put("/api/operatore/profilo").session(sessione).with(csrf()).accept(MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\"Mario\",\"cognome\":\"Rossi\",\"comuni\":[\"pozzuoli\"]}"))
                .andExpect(status().isOk());
        assertThat(comuniDiLavoro(operatore)).containsExactly("pozzuoli");
    }

    @Test
    @DisplayName("Un account non revocato o sconosciuto non si riattiva; OPT e operatori non riattivano nessuno")
    void rifiuti() throws Exception {
        String emailOpt = AccountConAccesso.email("opt");
        UUID opt = account.opt(emailOpt);
        String emailOperatore = AccountConAccesso.email("op");
        UUID operatore = account.operatore(emailOperatore);

        riattiva("opt", opt).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value(org.hamcrest.Matchers.containsString("non è revocato")));
        riattiva("opt", UUID.randomUUID()).andExpect(status().isNotFound());

        revoca("opt", opt);
        revoca("operatori", operatore);
        String emailAltra = AccountConAccesso.email("altra");
        account.opt(emailAltra);
        String emailAltroOperatore = AccountConAccesso.email("altro-op");
        account.operatore(emailAltroOperatore);
        for (MockHttpSession sessione : List.of(account.accedi(emailAltra), account.accedi(emailAltroOperatore))) {
            mvc.perform(post("/api/opt/" + opt + "/riattiva").session(sessione).with(csrf())
                    .accept(MediaType.APPLICATION_JSON)).andExpect(status().isForbidden());
            mvc.perform(post("/api/operatori/" + operatore + "/riattiva").session(sessione).with(csrf())
                    .accept(MediaType.APPLICATION_JSON)).andExpect(status().isForbidden());
        }
        assertThat(account.statoDi(opt)).isEqualTo("REVOCATO");
        assertThat(account.statoDi(operatore)).isEqualTo("REVOCATO");
    }

    @Test
    @DisplayName("Due riattivazioni contemporanee dello stesso account: ne riesce una sola")
    void riattivazioniInParallelo() throws Exception {
        UUID opt = account.opt(AccountConAccesso.email("parallela"));
        revoca("opt", opt);
        long versione = jdbc.queryForObject("select versione_credenziali from utenze_account where id = ?", Long.class, opt);
        CountDownLatch via = new CountDownLatch(1);
        ExecutorService esecutore = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> esiti = List.of(1, 2).stream().map(i -> esecutore.submit(() -> {
                via.await();
                try {
                    riattivazione.riattiva(attoreBanco, opt, RuoloUtente.OPT);
                    return true;
                } catch (OperazioneUtenzaNonConsentitaException e) {
                    return false;
                }
            })).toList();
            via.countDown();
            long riuscite = 0;
            for (Future<Boolean> esito : esiti) {
                riuscite += esito.get(30, TimeUnit.SECONDS) ? 1 : 0;
            }
            assertThat(riuscite).isEqualTo(1);
        } finally {
            esecutore.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select versione_credenziali from utenze_account where id = ?", Long.class, opt))
                .isEqualTo(versione + 1);
    }

    /** OPT attiva con sede, foto e referente, come dopo averli salvati dal profilo. */
    private UUID optConProfilo(String email) {
        UUID opt = account.opt(email);
        jdbc.update("""
                update utenze_profili_opt set sede_indirizzo = 'Via Toledo 156', sede_latitudine = 40.84,
                    sede_longitudine = 14.25, foto_versione = 1, referente_nome = 'Maria', referente_cognome = 'Rossi'
                where account_id = ?
                """, opt);
        jdbc.update("insert into utenze_foto_opt (account_id, tipo_mime, contenuto) values (?, 'image/png', ?)",
                opt, new byte[] { 1, 2, 3 });
        return opt;
    }

    private void revoca(String risorsa, UUID id) throws Exception {
        mvc.perform(post("/api/" + risorsa + "/" + id + "/revoca").session(banco).with(csrf())
                .accept(MediaType.APPLICATION_JSON)).andExpect(status().isOk());
    }

    private ResultActions fotoPerIlBanco(UUID opt) throws Exception {
        return mvc.perform(get("/api/erogatori/opt/" + opt + "/foto").session(banco));
    }

    private ResultActions riattiva(String risorsa, UUID id) throws Exception {
        return mvc.perform(post("/api/" + risorsa + "/" + id + "/riattiva").session(banco).with(csrf())
                .accept(MediaType.APPLICATION_JSON));
    }

    private void revocatoDa(UUID id, int anni) {
        Instant data = Instant.now().atZone(java.time.ZoneOffset.UTC).minusYears(anni).toInstant()
                .truncatedTo(ChronoUnit.SECONDS);
        jdbc.update("update utenze_account set revocato_il = ? where id = ?",
                java.sql.Timestamp.from(data), id);
    }

    private Instant datiScadutiFinoA(UUID id) {
        java.sql.Timestamp limite = jdbc.queryForObject("select dati_scaduti_fino_a from utenze_account where id = ?",
                java.sql.Timestamp.class, id);
        return limite == null ? null : limite.toInstant();
    }

    private List<String> comuniDiLavoro(UUID operatore) {
        return jdbc.queryForList("select comune_codice from utenze_operatori_comuni where account_id = ?",
                String.class, operatore);
    }

    private Map<String, Object> profilo(UUID opt) {
        return jdbc.queryForMap("select * from utenze_profili_opt where account_id = ?", opt);
    }

    private boolean fotoPresente(UUID opt) {
        return jdbc.queryForObject("select count(*) from utenze_foto_opt where account_id = ?", Integer.class, opt) == 1;
    }
}
