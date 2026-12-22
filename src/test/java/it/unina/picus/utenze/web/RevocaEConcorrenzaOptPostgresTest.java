package it.unina.picus.utenze.web;

import it.unina.picus.shared.AttesaLock;
import it.unina.picus.shared.IntegrazionePostgresql;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.PostaDiProva;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.SceltaAttivazione;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.EsitoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.TokenAttivazioneNonValidoException;
import it.unina.picus.utenze.interno.dominio.TestoLegale;

@DisplayName("Registrazione, reinvio e revoca concorrente OPT e Operatore su PostgreSQL (#26, #30, #44)")
@IntegrazionePostgresql
class RevocaEConcorrenzaOptPostgresTest {

    /** OPT e operatori attivano accettando i Termini, senza consenso alla misurazione delle aperture. */
    private static final SceltaAttivazione SOLO_TERMINI =
            new SceltaAttivazione(true, TestoLegale.TERMINI.versione());

    private static final String PASSWORD_TEST = "Password-Test-123";
    private static final Pattern PATTERN_ACCOUNT_ID = Pattern.compile("\"accountId\"\\s*:\\s*\"([^\"]+)\"");

    /** Il Banco che registra e revoca: esiste nel database, perché l'account ne registra l'autore. */
    private IdentitaAutenticata attoreBanco;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private RegistrazioneOptService registrazioneOptService;

    @Autowired
    private AttivazioneUtenzaService attivazioneUtenzaService;

    @Autowired
    private UtenzeApi utenzeApi;

    @Autowired
    private AmministrazioneUtenze amministrazione;

    /** La posta risponde come un server SMTP vero: le email accettate risultano inviate. */
    @Autowired
    private PostaDiProva posta;

    private MockHttpSession sessioneBanco;

    @BeforeEach
    void preparaSessioneBanco() throws Exception {
        posta.simulata(false);
        sessioneBanco = creaEAccedi("BANCO");
        attoreBanco = new IdentitaAutenticata(new DatiSintetici(jdbc).banco("Banco di prova"), RuoloUtente.BANCO);
    }

    @Test
    @DisplayName("Rifiuta nome booleano ed email con doppio punto prima di creare account o inviare email")
    void creaOpt_rifiutaTipoNonStringaEDoppioPuntoSenzaCreareAccount() throws Exception {
        int prima = jdbc.queryForObject("select count(*) from utenze_account", Integer.class);

        mvc.perform(post("/api/opt")
                        .session(sessioneBanco)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "codiceStruttura": "OPT-JSON-01",
                                  "nome": true,
                                  "comune": "napoli",
                                  "email": "valida@picus.test"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.nome").isString());

        mvc.perform(post("/api/opt")
                        .session(sessioneBanco)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "codiceStruttura": "OPT-JSON-02",
                                  "nome": "OPT Test",
                                  "comune": "napoli",
                                  "email": "doppio..punto@picus.test"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.email").isString());

        int dopo = jdbc.queryForObject("select count(*) from utenze_account", Integer.class);
        assertThat(dopo).isEqualTo(prima);
        assertThat(posta.attivazioniTentate()).isEmpty();
    }

    @Test
    @DisplayName("Con errore SMTP restituisce invitoInviato=false e consente il reinvio successivo")
    void creaOpt_conErroreSmtp_segnalaInvitoNonInviatoEConsenteReinvio() throws Exception {
        posta.rifiutaTutte();

        String codice = "OPT-SMTP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String emailOpt = "smtp-" + UUID.randomUUID() + "@picus.test";

        String response = mvc.perform(post("/api/opt")
                        .session(sessioneBanco)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "codiceStruttura": "%s",
                                  "nome": "OPT Errore SMTP",
                                  "comune": "napoli",
                                  "email": "%s"
                                }
                                """.formatted(codice, emailOpt)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.invitoInviato").value(false))
                .andExpect(jsonPath("$.erroreInvio").value(true))
                .andReturn().getResponse().getContentAsString();

        Matcher matcher = PATTERN_ACCOUNT_ID.matcher(response);
        assertThat(matcher.find()).isTrue();
        String accountId = matcher.group(1);

        posta.accettaTutte();

        mvc.perform(post("/api/opt/" + accountId + "/reinvia-invito")
                        .session(sessioneBanco)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invitoInviato").value(true))
                .andExpect(jsonPath("$.erroreInvio").value(false));
    }

    @Test
    @DisplayName("Il reinvio sotto /api/opt rifiuta un account con ruolo OPERATORE in attesa")
    void reinviaInvito_rifiutaAccountNonOpt() throws Exception {
        UUID operatoreId = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, null, 'Operatore Test', 'OPERATORE', 'IN_ATTESA_DI_ATTIVAZIONE')
                """, operatoreId, "op-" + operatoreId + "@picus.test");

        mvc.perform(post("/api/opt/" + operatoreId + "/reinvia-invito")
                        .session(sessioneBanco)
                        .with(csrf()))
                .andExpect(status().isConflict());

        assertThat(posta.attivazioniTentate()).isEmpty();
    }

    @Test
    @DisplayName("Due reinvii concorrenti lasciano un solo token attivo utilizzabile")
    void reinviiConcorrenti_lascianoUnSoloTokenAttivo() throws Exception {
        String codice = "OPT-REINV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String emailOpt = "reinv-" + UUID.randomUUID() + "@picus.test";
        EsitoRegistrazioneOpt reg = registrazioneOptService.registraOpt(attoreBanco, new ComandoRegistrazioneOpt(
                codice, "OPT Reinvio Concorrente", "napoli", emailOpt
        ));
        UUID accountId = reg.accountId();
        String tokenIniziale = reg.datiInvio().tokenInChiaro();

        CountDownLatch pronti = new CountDownLatch(2);
        CountDownLatch via = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> taskReinvio = () -> {
                pronti.countDown();
                via.await(5, TimeUnit.SECONDS);
                return mvc.perform(post("/api/opt/" + accountId + "/reinvia-invito")
                                .session(sessioneBanco)
                                .with(csrf()))
                        .andReturn().getResponse().getStatus();
            };

            Future<Integer> f1 = pool.submit(taskReinvio);
            Future<Integer> f2 = pool.submit(taskReinvio);

            assertThat(pronti.await(5, TimeUnit.SECONDS)).isTrue();
            via.countDown();

            assertThat(f1.get(15, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(f2.get(15, TimeUnit.SECONDS)).isEqualTo(200);
        }

        int tokenAttivi = jdbc.queryForObject(
                "select count(*) from utenze_token_attivazione where account_id = ? and usato_il is null",
                Integer.class, accountId);
        assertThat(tokenAttivi).isEqualTo(1);
        assertThat(attivazioneUtenzaService.daAttivare(tokenIniziale).isPresent()).isFalse();

        String tokenSopravvissuto = posta.attivazioniTentate(emailOpt).stream()
                .map(PostaDiProva.Email::token)
                .filter(token -> attivazioneUtenzaService.daAttivare(token).isPresent())
                .findFirst()
                .orElseThrow();

        attivazioneUtenzaService.attivaAccount(tokenSopravvissuto, "PasswordSicura123!", SOLO_TERMINI);
        assertThat(utenzeApi.cercaAccount(accountId).orElseThrow().stato()).isEqualTo(StatoUtenza.ATTIVO);
    }

    @Test
    @DisplayName("Revoca manuale OPT e Operatore via HTTP: permessi BANCO, blocco non-BANCO, invalidazione token e conservazione anagrafica")
    void revocaManualeOptEOperatore_viaHttp() throws Exception {
        String codice = "OPT-REV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String emailOpt = "rev-opt-" + UUID.randomUUID() + "@picus.test";
        EsitoRegistrazioneOpt reg = registrazioneOptService.registraOpt(attoreBanco, new ComandoRegistrazioneOpt(
                codice, "OPT Da Revocare", "napoli", emailOpt
        ));
        UUID optId = reg.accountId();
        String tokenOpt = reg.datiInvio().tokenInChiaro();

        UUID operatoreId = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, 'Operatore Da Revocare', 'OPERATORE', 'ATTIVO')
                """, operatoreId, "rev-op-" + operatoreId + "@picus.test", encoder.encode(PASSWORD_TEST));

        // Un utente OPT non può revocare né OPT né Operatori (403 Forbidden)
        MockHttpSession sessioneOpt = creaEAccedi("OPT");
        mvc.perform(post("/api/opt/" + optId + "/revoca")
                        .session(sessioneOpt)
                        .with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/operatori/" + operatoreId + "/revoca")
                        .session(sessioneOpt)
                        .with(csrf()))
                .andExpect(status().isForbidden());

        // Il Banco revoca sia la OPT sia l'Operatore (200 OK)
        mvc.perform(post("/api/opt/" + optId + "/revoca")
                        .session(sessioneBanco)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("REVOCATO"));

        mvc.perform(post("/api/operatori/" + operatoreId + "/revoca")
                        .session(sessioneBanco)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("REVOCATO"));

        // Una seconda revoca sullo stesso account restituisce 409 Conflict
        mvc.perform(post("/api/opt/" + optId + "/revoca")
                        .session(sessioneBanco)
                        .with(csrf()))
                .andExpect(status().isConflict());

        // Token pendente invalidato e anagrafiche conservate in stato REVOCATO
        assertThat(attivazioneUtenzaService.daAttivare(tokenOpt).isPresent()).isFalse();
        assertThat(utenzeApi.cercaAccount(optId).orElseThrow().stato()).isEqualTo(StatoUtenza.REVOCATO);
        assertThat(utenzeApi.cercaAccount(operatoreId).orElseThrow().stato()).isEqualTo(StatoUtenza.REVOCATO);
    }

    /**
     * Revoca e attivazione serializzano sul lock dell'account, quindi l'ordine fra le due non è fissato:
     * se arriva prima l'attivazione, l'account si attiva e subito dopo viene revocato; se arriva prima la
     * revoca, l'attivazione è rifiutata. In entrambi i casi la revoca riesce e ha l'ultima parola.
     * I due ordini sono verificati in modo deterministico dai test successivi.
     */
    @Test
    @DisplayName("Revoca e attivazione simultanee: nessun deadlock e la revoca prevale")
    void revocaEAttivazioneSimultanee_nessunDeadlockERevocaPrevale() throws Exception {
        EsitoRegistrazioneOpt reg = registraOptInAttesa("OPT-CONC-");
        UUID accountId = reg.accountId();
        String token = reg.datiInvio().tokenInChiaro();

        CountDownLatch pronti = new CountDownLatch(2);
        CountDownLatch via = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Callable<Throwable> taskRevoca = () -> {
                pronti.countDown();
                via.await(5, TimeUnit.SECONDS);
                return esito(() -> amministrazione.revocaUtenzaOpt(attoreBanco, accountId));
            };

            Callable<Throwable> taskAttivazione = () -> {
                pronti.countDown();
                via.await(5, TimeUnit.SECONDS);
                return esito(() -> attivazioneUtenzaService.attivaAccount(token, "PasswordSicura123!", SOLO_TERMINI));
            };

            Future<Throwable> fRevoca = pool.submit(taskRevoca);
            Future<Throwable> fAttivazione = pool.submit(taskAttivazione);

            assertThat(pronti.await(5, TimeUnit.SECONDS)).isTrue();
            via.countDown();

            Throwable errRevoca = fRevoca.get(15, TimeUnit.SECONDS);
            Throwable errAttivazione = fAttivazione.get(15, TimeUnit.SECONDS);

            assertThat(errRevoca).as("la revoca riesce in qualunque ordine").isNull();
            assertThat(errAttivazione)
                    .as("l'attivazione riesce se arriva prima della revoca, altrimenti è rifiutata")
                    .satisfiesAnyOf(
                            e -> assertThat(e).isNull(),
                            e -> assertThat(e).isInstanceOf(TokenAttivazioneNonValidoException.class));
        }

        assertThat(utenzeApi.cercaAccount(accountId).orElseThrow().stato()).isEqualTo(StatoUtenza.REVOCATO);
        assertThatThrownBy(() -> attivazioneUtenzaService.attivaAccount(token, "AltraPassword123!", SOLO_TERMINI))
                .isInstanceOf(TokenAttivazioneNonValidoException.class);
    }

    @Test
    @DisplayName("Revoca in attesa prima dell'attivazione: la revoca riesce e l'attivazione è rifiutata")
    void revocaPrimaDellAttivazione_attivazioneRifiutata() throws Exception {
        EsitoRegistrazioneOpt reg = registraOptInAttesa("OPT-REV1-");
        UUID accountId = reg.accountId();
        String token = reg.datiInvio().tokenInChiaro();

        List<Throwable> esiti = inOrdineSulLockDellAccount(accountId,
                () -> amministrazione.revocaUtenzaOpt(attoreBanco, accountId),
                () -> attivazioneUtenzaService.attivaAccount(token, "PasswordSicura123!", SOLO_TERMINI));

        assertThat(esiti.get(0)).as("la revoca riesce").isNull();
        assertThat(esiti.get(1)).as("l'attivazione dopo la revoca è rifiutata")
                .isInstanceOf(TokenAttivazioneNonValidoException.class);
        assertThat(utenzeApi.cercaAccount(accountId).orElseThrow().stato()).isEqualTo(StatoUtenza.REVOCATO);
    }

    @Test
    @DisplayName("Attivazione in attesa prima della revoca: l'account si attiva e la revoca lo revoca comunque")
    void attivazionePrimaDellaRevoca_revocaPrevale() throws Exception {
        EsitoRegistrazioneOpt reg = registraOptInAttesa("OPT-ATT1-");
        UUID accountId = reg.accountId();
        String token = reg.datiInvio().tokenInChiaro();

        List<Throwable> esiti = inOrdineSulLockDellAccount(accountId,
                () -> attivazioneUtenzaService.attivaAccount(token, "PasswordSicura123!", SOLO_TERMINI),
                () -> amministrazione.revocaUtenzaOpt(attoreBanco, accountId));

        assertThat(esiti.get(0)).as("l'attivazione arrivata prima riesce").isNull();
        assertThat(esiti.get(1)).as("la revoca di un account appena attivato riesce").isNull();
        assertThat(utenzeApi.cercaAccount(accountId).orElseThrow().stato()).isEqualTo(StatoUtenza.REVOCATO);
        assertThatThrownBy(() -> attivazioneUtenzaService.attivaAccount(token, "AltraPassword123!", SOLO_TERMINI))
                .isInstanceOf(TokenAttivazioneNonValidoException.class);
    }

    private EsitoRegistrazioneOpt registraOptInAttesa(String prefissoCodice) {
        String codice = prefissoCodice + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String emailOpt = "conc-" + UUID.randomUUID() + "@picus.test";
        return registrazioneOptService.registraOpt(attoreBanco, new ComandoRegistrazioneOpt(
                codice, "OPT Concorrente", "napoli", emailOpt
        ));
    }

    /** Operazione del servizio eseguita da un thread del test. */
    @FunctionalInterface
    private interface Operazione {
        void esegui() throws Exception;
    }

    private static Throwable esito(Operazione operazione) {
        return catchThrowable(operazione::esegui);
    }

    /**
     * Esegue le operazioni nell'ordine dato, mettendole in coda sul lock della riga dell'account.
     *
     * Il test tiene {@code FOR UPDATE} sull'account, su cui revoca e attivazione prendono il loro primo
     * lock. Avvia la prima operazione e attende che PostgreSQL la mostri in attesa di quel lock, poi
     * fa lo stesso con la seconda, e infine rilascia: PostgreSQL concede il lock della riga nell'ordine
     * di arrivo, quindi l'ordine non dipende dallo scheduler dei thread.
     *
     * @return esito di ogni operazione, nell'ordine; {@code null} se è riuscita
     */
    private List<Throwable> inOrdineSulLockDellAccount(UUID accountId, Operazione... operazioni)
            throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(operazioni.length)) {
            List<Future<Throwable>> esiti = new CopyOnWriteArrayList<>();
            try (Connection blocco = dataSource.getConnection()) {
                blocco.setAutoCommit(false);
                int processoDelBlocco;
                try (PreparedStatement lock = blocco.prepareStatement(
                        "select pg_backend_pid() from utenze_account where id = ? for update")) {
                    lock.setObject(1, accountId);
                    try (ResultSet riga = lock.executeQuery()) {
                        assertThat(riga.next()).as("account da bloccare non trovato").isTrue();
                        processoDelBlocco = riga.getInt(1);
                    }
                }
                try {
                    for (int i = 0; i < operazioni.length; i++) {
                        Operazione operazione = operazioni[i];
                        esiti.add(pool.submit(() -> esito(operazione)));
                        AttesaLock.attendiInCoda(jdbc, processoDelBlocco, i + 1, "operazioni sul lock dell'account");
                    }
                } finally {
                    blocco.rollback();
                }
            }
            List<Throwable> risultati = new ArrayList<>();
            for (Future<Throwable> esito : esiti) {
                risultati.add(esito.get(15, TimeUnit.SECONDS));
            }
            return risultati;
        }
    }

    private MockHttpSession creaEAccedi(String ruolo) throws Exception {
        UUID id = UUID.randomUUID();
        String email = ruolo.toLowerCase() + "-" + id + "@picus.test";
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, ?, 'ATTIVO')
                """, id, email, encoder.encode(PASSWORD_TEST), "Utente " + ruolo, ruolo);

        MvcResult login = mvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD_TEST + "\"}"))
                .andReturn();
        assertThat(login.getResponse().getStatus()).isEqualTo(204);
        MockHttpSession sessione = (MockHttpSession) login.getRequest().getSession(false);
        assertThat(sessione).isNotNull();
        return sessione;
    }
}