package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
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
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService;
import it.unina.picus.utenze.interno.applicazione.CambioEmailAccount;
import it.unina.picus.utenze.interno.applicazione.EmailNonDisponibileException;
import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.EsitoRegistrazioneOpt;

/**
 * Il Banco cambia l'email di accesso di un'OPT (#406) o di un operatore sulla stessa utenza, con PostgreSQL e
 * sicurezza reali.
 */
@IntegrazionePostgresql
@DisplayName("Cambio dell'email di accesso di un'OPT o di un operatore su PostgreSQL")
class CambioEmailAccountPostgresTest {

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
    private CambioEmailAccount cambio;
    @Autowired
    private RegistrazioneOptService registrazione;
    @Autowired
    private AttivazioneUtenzaService attivazione;
    @Autowired
    private RecuperoPasswordService recupero;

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
    @DisplayName("OPT attiva: stessa utenza e password con il nuovo indirizzo, il vecchio non entra e il link di recupero già inviato non vale più")
    void optAttiva() throws Exception {
        String vecchia = AccountConAccesso.email("vecchia");
        UUID opt = account.opt(vecchia);
        String linkRecupero = recupero.preparaLink(vecchia).orElseThrow().tokenInChiaro();
        String nuova = AccountConAccesso.email("nuova");

        cambia(opt, "{\"email\":\"  " + nuova.toUpperCase() + " \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value(opt.toString()))
                .andExpect(jsonPath("$.email").value(nuova))
                .andExpect(jsonPath("$.stato").value("ATTIVO"))
                .andExpect(jsonPath("$.invitoInviato").value(false))
                .andExpect(jsonPath("$.erroreInvio").value(false));

        assertThat(account.emailDi(opt)).isEqualTo(nuova);
        assertThat(recupero.isLinkValido(linkRecupero)).isFalse();
        assertThat(recupero.preparaLink(vecchia)).isEmpty();
        assertThat(account.statoAccesso(vecchia)).isEqualTo(401);
        assertThat(account.statoAccesso(nuova)).isEqualTo(204);
    }

    @Test
    @DisplayName("OPT in attesa: il link al vecchio indirizzo non attiva più, ne parte subito uno nuovo al nuovo")
    void optInAttesa() throws Exception {
        EsitoRegistrazioneOpt registrata = registraInAttesa();
        String vecchioLink = registrata.datiInvio().tokenInChiaro();
        String nuova = AccountConAccesso.email("attesa-nuova");

        cambia(registrata.accountId(), "{\"email\":\"" + nuova + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("IN_ATTESA_DI_ATTIVAZIONE"))
                .andExpect(jsonPath("$.messaggio").value(org.hamcrest.Matchers.containsString("Nuovo link di attivazione")));

        assertThat(attivazione.daAttivare(vecchioLink).isPresent()).isFalse();
        assertThat(linkAttivazioneValidi(registrata.accountId())).isEqualTo(1);
        assertThat(attivazione.preparaTokenPerEmail(nuova)).isPresent();
    }

    @Test
    @DisplayName("Indirizzo di un altro account, anche revocato, uguale all'attuale o non valido: rifiutato sul campo email")
    void indirizziRifiutati() throws Exception {
        String attuale = AccountConAccesso.email("attuale");
        UUID opt = account.opt(attuale);
        String occupato = AccountConAccesso.email("occupato");
        account.operatore(occupato);
        String revocato = AccountConAccesso.email("revocato");
        UUID altra = account.opt(revocato);
        mvc.perform(post("/api/opt/" + altra + "/revoca").session(banco).with(csrf())).andExpect(status().isOk());

        cambia(opt, "{\"email\":\"" + occupato.toUpperCase() + "\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.campi.email").exists());
        cambia(opt, "{\"email\":\"" + revocato + "\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.campi.email").value(org.hamcrest.Matchers.containsString("revocat")));
        cambia(opt, "{\"email\":\"" + attuale + "\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.email").value("È già l'indirizzo di accesso di questo account."));
        cambia(opt, "{\"email\":\"non-valida@@picus\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.email").exists());
        cambia(opt, "{\"email\":true}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.email").exists());

        assertThat(account.emailDi(opt)).isEqualTo(attuale);
    }

    @Test
    @DisplayName("Account revocato, del ruolo sbagliato per l'indirizzo, del Banco o inesistente: nessun cambio")
    void accountNonAmmessi() throws Exception {
        String revocata = AccountConAccesso.email("revocata");
        UUID opt = account.opt(revocata);
        mvc.perform(post("/api/opt/" + opt + "/revoca").session(banco).with(csrf())).andExpect(status().isOk());
        String emailOperatore = AccountConAccesso.email("operatore");
        UUID operatore = account.operatore(emailOperatore);
        UUID altroBanco = account.banco(AccountConAccesso.email("altro-banco"));
        String libera = "{\"email\":\"" + AccountConAccesso.email("libera") + "\"}";

        cambia(opt, libera).andExpect(status().isConflict());
        cambia(operatore, libera).andExpect(status().isConflict());
        cambia("operatori", opt, libera).andExpect(status().isConflict());
        cambia("operatori", altroBanco, libera).andExpect(status().isConflict());
        cambia(UUID.randomUUID(), libera).andExpect(status().isNotFound());
        cambia("operatori", UUID.randomUUID(), libera).andExpect(status().isNotFound());

        assertThat(account.emailDi(opt)).isEqualTo(revocata);
        assertThat(account.emailDi(operatore)).isEqualTo(emailOperatore);
    }

    @Test
    @DisplayName("Operatore attivo: stessa utenza e password con il nuovo indirizzo, il vecchio non entra, e il registro lo annota")
    void operatoreAttivo() throws Exception {
        String vecchia = AccountConAccesso.email("op-vecchia");
        UUID operatore = account.operatore(vecchia);
        String linkRecupero = recupero.preparaLink(vecchia).orElseThrow().tokenInChiaro();
        String nuova = AccountConAccesso.email("op-nuova");

        cambia("operatori", operatore, "{\"email\":\"" + nuova + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value(operatore.toString()))
                .andExpect(jsonPath("$.email").value(nuova))
                .andExpect(jsonPath("$.stato").value("ATTIVO"));

        assertThat(account.emailDi(operatore)).isEqualTo(nuova);
        assertThat(recupero.isLinkValido(linkRecupero)).isFalse();
        assertThat(account.statoAccesso(vecchia)).isEqualTo(401);
        assertThat(account.statoAccesso(nuova)).isEqualTo(204);
        assertThat(jdbc.queryForObject("""
                select count(*) from registro_operazioni
                where operazione = 'OPERATORE_EMAIL' and risorsa = ? and esito = 'RIUSCITA'
                """, Integer.class, operatore.toString())).isEqualTo(1);
    }

    @Test
    @DisplayName("Un'OPT o un operatore non cambiano l'email di accesso di un account, nemmeno la propria")
    void soloIlBanco() throws Exception {
        String emailOpt = AccountConAccesso.email("opt");
        UUID opt = account.opt(emailOpt);
        String emailOperatore = AccountConAccesso.email("op");
        UUID operatore = account.operatore(emailOperatore);

        for (MockHttpSession sessione : List.of(account.accedi(emailOpt), account.accedi(emailOperatore))) {
            for (String indirizzo : List.of("/api/opt/" + opt + "/email", "/api/operatori/" + operatore + "/email")) {
                mvc.perform(put(indirizzo).session(sessione).with(csrf())
                                .accept(MediaType.APPLICATION_JSON).contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\":\"" + AccountConAccesso.email("furto") + "\"}"))
                        .andExpect(status().isForbidden());
            }
        }
        assertThat(account.emailDi(opt)).isEqualTo(emailOpt);
        assertThat(account.emailDi(operatore)).isEqualTo(emailOperatore);
    }

    @Test
    @DisplayName("Due OPT che prendono lo stesso indirizzo nello stesso momento: ci riesce una sola")
    void stessoIndirizzoInParallelo() throws Exception {
        UUID prima = account.opt(AccountConAccesso.email("prima"));
        UUID seconda = account.opt(AccountConAccesso.email("seconda"));
        String conteso = AccountConAccesso.email("conteso");
        CountDownLatch via = new CountDownLatch(1);
        ExecutorService esecutore = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> esiti = List.of(prima, seconda).stream().map(opt -> esecutore.submit(() -> {
                via.await();
                try {
                    cambio.cambia(attoreBanco, RuoloUtente.OPT, opt, conteso);
                    return true;
                } catch (EmailNonDisponibileException e) {
                    return false;
                }
            })).toList();
            via.countDown();
            long riusciti = 0;
            for (Future<Boolean> esito : esiti) {
                riusciti += esito.get(30, TimeUnit.SECONDS) ? 1 : 0;
            }
            assertThat(riusciti).isEqualTo(1);
        } finally {
            esecutore.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from utenze_account where email = ?", Integer.class, conteso))
                .isEqualTo(1);
    }

    private ResultActions cambia(UUID opt, String corpo) throws Exception {
        return cambia("opt", opt, corpo);
    }

    private ResultActions cambia(String risorsa, UUID account, String corpo) throws Exception {
        return mvc.perform(put("/api/" + risorsa + "/" + account + "/email").session(banco).with(csrf())
                .accept(MediaType.APPLICATION_JSON).contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private EsitoRegistrazioneOpt registraInAttesa() {
        String codice = "OPT-EM-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        return registrazione.registraOpt(attoreBanco, new ComandoRegistrazioneOpt(
                codice, "OPT in attesa", "napoli", AccountConAccesso.email("attesa")));
    }

    private int linkAttivazioneValidi(UUID opt) {
        return jdbc.queryForObject("""
                select count(*) from utenze_token_attivazione
                where account_id = ? and usato_il is null and scadenza > now()
                """, Integer.class, opt);
    }
}
