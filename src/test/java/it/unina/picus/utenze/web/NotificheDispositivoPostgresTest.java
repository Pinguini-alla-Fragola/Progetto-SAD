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
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.DispositiviNotificheApi;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.web.ClientPasskey.Account;

import jakarta.servlet.http.Cookie;

/*
Notifiche dell'app sul dispositivo connesso con la catena di sicurezza reale e PostgreSQL reale: registrazione del
token di Firebase, legame con il dispositivo di «Resta connesso», invio dopo il commit di una notifica. Firebase è
sostituito da un postino che registra gli avvisi.
Tecniche: classi di equivalenza sulle sessioni (con dispositivo, senza, anonima), sui token (valido, vuoto, troppo
lungo) e sui dettagli del testo (pratica con appuntamento, comunicazione con allegati, trimestre); transizioni di
stato del dispositivo (registrato, token spostato, tolto, uscita, cambio delle credenziali, scadenza, revoca
dell'account); controlli negativi accanto ai positivi.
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
        Accesso accesso = accedi(account);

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
        Accesso accesso = accedi(account);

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

        registra(accedi(primo), token);
        registra(accedi(secondo), token);

        assertThat(dispositivi.destinatario(primo.id())).isEmpty();
        assertThat(dispositivi.destinatario(secondo.id()).orElseThrow().token()).containsExactly(token);
    }

    @Test
    @DisplayName("Una sessione non legata a un dispositivo connesso è rifiutata con 409 e non salva nulla")
    void senzaDispositivo() throws Exception {
        Account account = client.nuovoAccount("BANCO");
        Accesso accesso = accedi(account);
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
        Accesso accesso = accedi(account);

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
        Accesso accesso = accedi(account);
        assertThat(stato(mvc.perform(put(NOTIFICHE).session(accesso.sessione())
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"t\"}")))).isEqualTo(403);
        assertThat(dispositivi.destinatario(account.id())).isEmpty();
    }

    @Test
    @DisplayName("L'app che spegne le notifiche toglie il token; l'uscita lo toglie con il dispositivo")
    void toltoEUscita() throws Exception {
        Account account = client.nuovoAccount("OPT");
        Accesso accesso = accedi(account);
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
        registra(accedi(cambiato), "a-" + cambiato.id());
        jdbc.update("update utenze_account set versione_credenziali = versione_credenziali + 1 where id = ?",
                cambiato.id());

        Account scaduto = client.nuovoAccount("OPT");
        registra(accedi(scaduto), "b-" + scaduto.id());
        jdbc.update("update utenze_accessi_persistenti set creato_il = now() - interval '31 days', "
                + "usato_il = now() - interval '31 days', scadenza = now() - interval '1 day' "
                + "where account_id = ?", scaduto.id());

        Account revocato = client.nuovoAccount("OPERATORE");
        registra(accedi(revocato), "c-" + revocato.id());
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
        registra(accedi(banco), token);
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
    @DisplayName("Il testo porta misura del progetto, comune, appuntamento e allegati, mai testi scritti dal Banco")
    void testoConIDettagli() throws Exception {
        Account banco = client.nuovoAccount("BANCO");
        String token = "dettagli-" + banco.id();
        registra(accedi(banco), token);
        int anno = 2000 + (int) (Math.abs(banco.id().getMostSignificantBits()) % 900);
        // Gli identificativi contengono le cifre del recapito sintetico: le pagine dell'avviso le mostrano.
        UUID comunicazione = conCifreDelRecapito();
        DatiSintetici dati = new DatiSintetici(jdbc);
        UUID opt = dati.opt("OPT delle notifiche " + banco.id(), "pozzuoli");
        UUID richiesta = dati.richiesta(conCifreDelRecapito(), opt, dati.misura("M01"), "pozzuoli", "PRESA_IN_CARICO",
                Instant.now());

        transazioni.executeWithoutResult(stato -> {
            jdbc.update("""
                    insert into comunicazioni (id, mittente_id, titolo, testo, tipo_destinatari, inviata_il, genere)
                    values (?, ?, 'Pacco per Maria Esposito, tel. 333 000 0000', 'Testo riservato a PICUS',
                            'TUTTE_LE_OPT', now(), 'COMUNICAZIONE')
                    """, comunicazione, banco.id());
            for (String nome : List.of("orari.pdf", "mappa.png")) {
                jdbc.update("""
                        insert into comunicazioni_allegati
                            (id, comunicazione_id, nome_file, tipo_mime, dimensione_byte, contenuto)
                        values (?, ?, ?, 'application/pdf', 1, '\\x25'::bytea)
                        """, UUID.randomUUID(), comunicazione, nome);
            }
            jdbc.update("""
                    insert into comunicazioni_avvisi_operativi (id, destinatario_id, tipo, registrato_il, comunicazione_id)
                    values (?, ?, 'COMUNICAZIONE_RICEVUTA', now(), ?)
                    """, UUID.randomUUID(), banco.id(), comunicazione);
            jdbc.update("""
                    insert into comunicazioni_avvisi_operativi
                        (id, richiesta_id, destinatario_id, tipo, registrato_il, nome_misura, comune_codice,
                         appuntamento_il)
                    values (?, ?, ?, 'ACCORDO_CONFERMATO', now(), 'Spesa per Maria Esposito', 'pozzuoli',
                            '2030-12-19T09:30:00Z')
                    """, UUID.randomUUID(), richiesta, banco.id());
            jdbc.update("""
                    insert into comunicazioni_avvisi_operativi
                        (id, richiesta_id, destinatario_id, tipo, registrato_il, nome_misura, comune_codice,
                         appuntamento_il)
                    values (?, ?, ?, 'PROPOSTA_APPUNTAMENTO', now(), 'Accoglienza e ascolto', 'pozzuoli',
                            '2030-12-20T09:30:00Z')
                    """, UUID.randomUUID(), richiesta, banco.id());
            monitoraggio.notificaSchedeComplete(anno, 3);
        });

        List<AvvisoDispositivo> avvisi = postino.attesi(token, 4);
        assertThat(avvisi).extracting(AvvisoDispositivo::testo).containsExactlyInAnyOrder(
                "Con 2 allegati.\nTocca per leggerla in PICUS.",
                "Appuntamento giovedì 19 dicembre 2030 alle 10:30\nRichiesta da Pozzuoli.",
                "Venerdì 20 dicembre 2030 alle 10:30\n"
                        + "Accoglienza e ascolto · Pozzuoli. Accettala o proponi un’altra data.",
                "Tutti gli operatori hanno inviato la scheda del 3° trimestre " + anno + ".");
        assertThat(avvisi).extracting(AvvisoDispositivo::indirizzo).as("le pagine della pratica e della comunicazione")
                .filteredOn(indirizzo -> indirizzo.contains("33333333")).hasSize(3);
        assertThat(avvisi).as("misura scritta dal Banco, oggetto e testo restano fuori dal messaggio per Firebase")
                .allSatisfy(avviso -> assertThat(List.of(avviso.titolo(), avviso.testo(), avviso.indirizzo()))
                        .noneMatch(campo -> campo.contains("Maria Esposito") || campo.contains("333 000 0000")
                                || campo.contains("riservato")));
        assertThat(avvisi).allSatisfy(avviso -> assertThat(avviso.avvenutaIl()).isBefore(avviso.scadenza()));
    }

    /** Un identificativo nuovo che comincia con le cifre del recapito sintetico «333 000 0000». */
    private static UUID conCifreDelRecapito() {
        return UUID.fromString("33333333" + UUID.randomUUID().toString().substring(8));
    }

    @Test
    @DisplayName("Le righe che esistevano prima della migrazione non partono: la colonna nasce falsa")
    void righeEsistenti() {
        assertThat(jdbc.queryForObject("""
                select column_default from information_schema.columns
                 where table_name = 'comunicazioni_avvisi_operativi' and column_name = 'da_inviare'
                """, String.class)).isEqualTo("true");
    }

    /** Accesso con password: ogni accesso riuscito lega la sessione al dispositivo di «Resta connesso». */
    private Accesso accedi(Account account) throws Exception {
        MvcResult esito = mvc.perform(post("/login").with(csrf()).param("username", account.email())
                .param("password", PASSWORD)).andReturn();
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

        /** Aspetta gli avvisi al più cinque secondi: il giro parte su un altro thread dopo il commit. */
        List<AvvisoDispositivo> attesi(String token, int quanti) throws InterruptedException {
            Instant limite = Instant.now().plusSeconds(5);
            while (Instant.now().isBefore(limite)) {
                List<AvvisoDispositivo> arrivati = per(token);
                if (arrivati.size() >= quanti) {
                    return arrivati;
                }
                Thread.sleep(50);
            }
            throw new AssertionError("Meno di " + quanti + " avvisi per il dispositivo entro 5 secondi");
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
