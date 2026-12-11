package it.unina.picus.utenze.web;

import static it.unina.picus.utenze.web.ClientPasskey.PASSWORD;
import static it.unina.picus.utenze.web.ClientPasskey.sessione;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi;
import it.unina.picus.comunicazioni.interno.dominio.AvvisoDispositivo;
import it.unina.picus.comunicazioni.interno.dominio.PostinoNotifiche;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.DispositiviNotificheApi;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.web.ClientPasskey.Account;

import jakarta.servlet.http.Cookie;

/*
Notifiche dell'app sul dispositivo connesso con la catena di sicurezza reale e PostgreSQL reale: registrazione del
token di Firebase, legame con il dispositivo di «Resta connesso», invio dopo il commit di una notifica. Firebase è
sostituito da un postino che registra gli avvisi.
Tecniche: classi di equivalenza sulle sessioni (con dispositivo, senza, anonima) e sui token (valido, vuoto, troppo
lungo); transizioni di stato del dispositivo (registrato, token spostato, tolto, uscita, cambio delle credenziali,
scadenza, revoca dell'account); controlli negativi accanto ai positivi.
*/
@DisplayName("Notifiche dell'app sul dispositivo connesso su PostgreSQL")
@IntegrazionePostgresql
@Import(NotificheDispositivoPostgresTest.PostinoDiProva.class)
class NotificheDispositivoPostgresTest {

    private static final String NOTIFICHE = "/api/account/dispositivo/notifiche";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private LimitatoreAccessi limitatore;
    @Autowired
    private DispositiviNotificheApi dispositivi;
    @Autowired
    private NotificheMonitoraggioApi monitoraggio;
    @Autowired
    private TransactionTemplate transazioni;
    @Autowired
    private PostinoRegistratore postino;
    @Value("${picus.app.base-url}")
    private String origine;

    private ClientPasskey client;

    @BeforeEach
    void prepara() {
        limitatore.azzeraTutto();
        client = new ClientPasskey(mvc, jdbc, encoder.encode(PASSWORD), origine);
    }

    @Test
    @DisplayName("Dopo l'accesso con il dispositivo l'app registra il token, che arriva al modulo delle notifiche")
    void registrazione() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Accesso accesso = accedi(account, true);

        assertThat(stato(registra(accesso, "token-" + account.id()))).isEqualTo(204);
        var destinatario = dispositivi.destinatario(account.id()).orElseThrow();
        assertThat(destinatario.ruolo()).isEqualTo(RuoloUtente.OPT);
        assertThat(destinatario.token()).containsExactly("token-" + account.id());
        assertThat(destinatario.toString()).doesNotContain("token-");
    }

    @Test
    @DisplayName("Un nuovo token sostituisce quello di prima dello stesso dispositivo")
    void sostituzione() throws Exception {
        Account account = client.nuovoAccount("OPERATORE");
        Accesso accesso = accedi(account, true);

        registra(accesso, "vecchio-" + account.id());
        registra(accesso, "nuovo-" + account.id());

        assertThat(dispositivi.destinatario(account.id()).orElseThrow().token())
                .containsExactly("nuovo-" + account.id());
    }

    @Test
    @DisplayName("Lo stesso token registrato da un nuovo accesso passa al nuovo dispositivo")
    void tokenSpostato() throws Exception {
        Account primo = client.nuovoAccount("OPT");
        Account secondo = client.nuovoAccount("OPT");
        String token = "condiviso-" + UUID.randomUUID();

        registra(accedi(primo, true), token);
        registra(accedi(secondo, true), token);

        assertThat(dispositivi.destinatario(primo.id())).isEmpty();
        assertThat(dispositivi.destinatario(secondo.id()).orElseThrow().token()).containsExactly(token);
    }

    @Test
    @DisplayName("Una sessione non legata a un dispositivo connesso è rifiutata con 409 e non salva nulla")
    void senzaDispositivo() throws Exception {
        Account account = client.nuovoAccount("BANCO");
        Accesso accesso = accedi(account, true);
        accesso.sessione().removeAttribute(RestaConnessoFilter.DISPOSITIVO);

        MvcResult esito = registra(accesso, "token-" + account.id()).andReturn();

        assertThat(esito.getResponse().getStatus()).isEqualTo(409);
        assertThat(esito.getResponse().getContentAsString())
                .contains(NotificheDispositivoController.MESSAGGIO_SENZA_DISPOSITIVO);
        assertThat(dispositivi.destinatario(account.id())).isEmpty();
    }

    @Test
    @DisplayName("Token vuoto, assente o troppo lungo: 400 e niente salvato")
    void tokenNonValido() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Accesso accesso = accedi(account, true);

        assertThat(stato(registra(accesso, " "))).isEqualTo(400);
        assertThat(stato(registra(accesso, "x".repeat(4097)))).isEqualTo(400);
        assertThat(stato(mvc.perform(put(NOTIFICHE).with(csrf()).session(accesso.sessione())
                .contentType(MediaType.APPLICATION_JSON).content("{}")))).isEqualTo(400);
        assertThat(stato(registra(accesso, "x".repeat(4096)))).isEqualTo(204);
        assertThat(dispositivi.destinatario(account.id()).orElseThrow().token()).containsExactly("x".repeat(4096));
    }

    @Test
    @DisplayName("Senza accesso o senza token CSRF la registrazione non passa")
    void senzaAccesso() throws Exception {
        int anonimo = stato(mvc.perform(put(NOTIFICHE).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"t\"}")));
        assertThat(anonimo).isIn(302, 401, 403);

        Account account = client.nuovoAccount("OPT");
        Accesso accesso = accedi(account, true);
        assertThat(stato(mvc.perform(put(NOTIFICHE).session(accesso.sessione())
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"t\"}")))).isEqualTo(403);
        assertThat(dispositivi.destinatario(account.id())).isEmpty();
    }

    @Test
    @DisplayName("L'app che spegne le notifiche toglie il token; l'uscita lo toglie con il dispositivo")
    void toltoEUscita() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Accesso accesso = accedi(account, true);
        registra(accesso, "token-" + account.id());

        assertThat(stato(mvc.perform(delete(NOTIFICHE).with(csrf()).session(accesso.sessione())))).isEqualTo(204);
        assertThat(dispositivi.destinatario(account.id())).isEmpty();

        registra(accesso, "token-" + account.id());
        mvc.perform(post("/logout").with(csrf()).session(accesso.sessione()).cookie(accesso.cookie()));
        assertThat(dispositivi.destinatario(account.id())).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from utenze_token_notifiche where token = ?", Long.class,
                "token-" + account.id())).isZero();
    }

    @Test
    @DisplayName("Credenziali cambiate, dispositivo scaduto o account revocato: il token non riceve più nulla")
    void dispositivoNonPiuValido() throws Exception {
        Account cambiato = client.nuovoAccount("OPT");
        registra(accedi(cambiato, true), "a-" + cambiato.id());
        jdbc.update("update utenze_account set versione_credenziali = versione_credenziali + 1 where id = ?",
                cambiato.id());

        Account scaduto = client.nuovoAccount("OPT");
        registra(accedi(scaduto, true), "b-" + scaduto.id());
        jdbc.update("update utenze_accessi_persistenti set creato_il = now() - interval '31 days', "
                + "usato_il = now() - interval '31 days', scadenza = now() - interval '1 day' "
                + "where account_id = ?", scaduto.id());

        Account revocato = client.nuovoAccount("OPERATORE");
        registra(accedi(revocato, true), "c-" + revocato.id());
        jdbc.update("update utenze_account set stato = 'REVOCATO' where id = ?", revocato.id());

        assertThat(dispositivi.destinatario(cambiato.id())).isEmpty();
        assertThat(dispositivi.destinatario(scaduto.id())).isEmpty();
        assertThat(dispositivi.destinatario(revocato.id())).isEmpty();
    }

    @Test
    @DisplayName("Una notifica nuova parte dopo il commit verso il dispositivo, con titolo e pagina; poi più")
    void invioDopoIlCommit() throws Exception {
        Account banco = client.nuovoAccount("BANCO");
        String token = "banco-" + banco.id();
        registra(accedi(banco, true), token);
        int anno = 2000 + (int) (Math.abs(banco.id().getLeastSignificantBits()) % 900);

        transazioni.executeWithoutResult(stato -> monitoraggio.notificaSchedeComplete(anno, 2));

        AvvisoDispositivo avviso = postino.atteso(token);
        assertThat(avviso.titolo()).isEqualTo("Schede del trimestre complete");
        assertThat(avviso.indirizzo()).isEqualTo("/banco/dashboard?anno=" + anno + "&trimestre=2#rendicontazione");
        assertThat(jdbc.queryForObject("""
                select count(*) from comunicazioni_avvisi_operativi
                 where destinatario_id = ? and da_inviare
                """, Long.class, banco.id())).isZero();

        transazioni.executeWithoutResult(stato -> monitoraggio.notificaSchedeComplete(anno, 2));
        Thread.sleep(300);
        assertThat(postino.per(token)).as("la stessa notifica non si ripete").hasSize(1);
    }

    @Test
    @DisplayName("Le righe che esistevano prima della migrazione non partono: la colonna nasce falsa")
    void righeEsistenti() {
        assertThat(jdbc.queryForObject("""
                select column_default from information_schema.columns
                 where table_name = 'comunicazioni_avvisi_operativi' and column_name = 'da_inviare'
                """, String.class)).isEqualTo("true");
    }

    private Accesso accedi(Account account, boolean restaConnesso) throws Exception {
        var richiesta = post("/login").with(csrf()).param("username", account.email()).param("password", PASSWORD);
        if (restaConnesso) {
            richiesta.param("resta-connesso", "on");
        }
        MvcResult esito = mvc.perform(richiesta).andReturn();
        return new Accesso(sessione(esito), esito.getResponse().getCookie(RestaConnessoFilter.COOKIE));
    }

    private org.springframework.test.web.servlet.ResultActions registra(Accesso accesso, String token)
            throws Exception {
        return mvc.perform(put(NOTIFICHE).with(csrf()).session(accesso.sessione())
                .contentType(MediaType.APPLICATION_JSON).content(ClientPasskey.json(java.util.Map.of("token", token))));
    }

    private static int stato(org.springframework.test.web.servlet.ResultActions azioni) {
        return azioni.andReturn().getResponse().getStatus();
    }

    record Accesso(MockHttpSession sessione, Cookie cookie) {}

    /** Firebase sostituito: gli avvisi restano qui, per token. */
    static final class PostinoRegistratore implements PostinoNotifiche {

        record Consegna(String token, AvvisoDispositivo avviso) {}

        private final List<Consegna> consegne = new CopyOnWriteArrayList<>();

        @Override
        public EsitoInvio invia(String token, AvvisoDispositivo avviso) {
            consegne.add(new Consegna(token, avviso));
            return EsitoInvio.INVIATO;
        }

        List<AvvisoDispositivo> per(String token) {
            return consegne.stream().filter(c -> c.token().equals(token)).map(Consegna::avviso).toList();
        }

        /** Aspetta l'avviso al più cinque secondi: il giro parte su un altro thread dopo il commit. */
        AvvisoDispositivo atteso(String token) throws InterruptedException {
            Instant limite = Instant.now().plusSeconds(5);
            while (Instant.now().isBefore(limite)) {
                List<AvvisoDispositivo> arrivati = per(token);
                if (!arrivati.isEmpty()) {
                    return arrivati.getFirst();
                }
                Thread.sleep(50);
            }
            throw new AssertionError("Nessun avviso per il dispositivo entro 5 secondi");
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class PostinoDiProva {

        @Bean
        @Primary
        PostinoRegistratore postinoRegistratore() {
            return new PostinoRegistratore();
        }
    }
}
