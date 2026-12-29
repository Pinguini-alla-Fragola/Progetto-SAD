package it.unina.picus.utenze.web;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import it.unina.picus.shared.IntegrazioneTomcat;
import it.unina.picus.shared.PostaDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.SceltaAttivazione;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione;
import it.unina.picus.utenze.interno.applicazione.GiriInvitiOpt;
import it.unina.picus.utenze.interno.dominio.TestoLegale;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// I ritentativi rendono disponibile la riga e aspettano il controllo periodico: qui ogni secondo.
@IntegrazioneTomcat
@TestPropertySource(properties = "picus.utenze.importazione.intervallo-consegna-inviti=PT1S")
class ImportazioneOptTomcatTest {

    /** OPT e operatori attivano accettando i Termini, senza consenso alla misurazione delle aperture. */
    private static final SceltaAttivazione SOLO_TERMINI =
            new SceltaAttivazione(true, TestoLegale.TERMINI.versione());

    private static final String INTESTAZIONE = "codice_struttura,nome_opt,comune,email\n";
    private static final String BOUNDARY = "picus-csv-test";
    private static final String PASSWORD = "Password-di-prova-1";

    @LocalServerPort
    private int porta;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JsonMapper json;
    @Autowired
    private AttivazioneUtenzaService attivazione;
    @Autowired
    private ApplicationContext contesto;
    @Autowired
    private PostaDiProva posta;
    @MockitoSpyBean
    private ConsegnaLinkAttivazione consegnaLink;

    private HttpClient client;

    @Test
    void modelloCsvScaricabileSenzaSessione() throws Exception {
        var risposta = HttpClient.newHttpClient().send(richiesta("/dati/modello-opt.csv").GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(risposta.body()).contains("codice_struttura;nome_opt;comune;email").doesNotContain("codice_fiscale");
    }

    @BeforeEach
    void accediComeBanco() throws Exception {
        // Come un server SMTP vero, salvo i casi che la vogliono simulata.
        posta.simulata(false);
        String email = UUID.randomUUID() + "@picus.test";
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, 'Banco sintetico', 'BANCO', 'ATTIVO')
                """, UUID.randomUUID(), email, passwordEncoder.encode(PASSWORD));
        client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .cookieHandler(new CookieManager()).build();
        JsonNode csrf = tokenCsrf();
        var richiesta = richiesta("/api/auth/login")
                .header("Content-Type", "application/json")
                .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                .POST(HttpRequest.BodyPublishers.ofString(
                        json.writeValueAsString(Map.of("email", email, "password", PASSWORD))));
        assertThat(invia(richiesta).statusCode()).isEqualTo(204);
    }

    @Test
    void lePosizioniDiMolteOptSiLeggonoABlocchiEntroILimitiDiTomcat() throws Exception {
        UUID conSede = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, 'x', 'OPT con sede', 'OPT', 'ATTIVO')
                """, conSede, conSede + "@picus.test");
        jdbc.update("""
                insert into utenze_profili_opt (account_id, codice_struttura, comune_codice,
                        sede_indirizzo, sede_latitudine, sede_longitudine)
                values (?, ?, 'napoli', 'Via Toledo 10', 40.8413, 14.2488)
                """, conSede, "POS-" + conSede.toString().substring(0, 8));
        var ids = new ArrayList<UUID>();
        ids.add(conSede);
        for (int i = 1; i < 205; i++) {
            ids.add(UUID.randomUUID());
        }

        int trovate = 0;
        for (int inizio = 0; inizio < ids.size(); inizio += 40) {
            var risposta = invia(richiesta(urlPosizioni(ids.subList(inizio, Math.min(ids.size(), inizio + 40)))).GET());
            assertThat(risposta.statusCode()).isEqualTo(200);
            trovate += json.readTree(risposta.body()).size();
        }
        assertThat(trovate).isEqualTo(1);
        assertThat(invia(richiesta(urlPosizioni(ids.subList(0, PosizioniErogatoriController.MASSIMO_ID))).GET())
                .statusCode()).isEqualTo(200);
        assertThat(invia(richiesta(urlPosizioni(ids.subList(0, PosizioniErogatoriController.MASSIMO_ID + 1))).GET())
                .statusCode()).isEqualTo(400);
    }

    private static String urlPosizioni(List<UUID> ids) {
        return "/api/erogatori/opt/posizioni?" + String.join("&", ids.stream().map(id -> "id=" + id).toList());
    }

    @Test
    void importa450OptSenzaAttendereSmtpENonPerdeInviti() throws Exception {
        var primoInvio = new CountDownLatch(1);
        var sbloccaSmtp = new CountDownLatch(1);
        var completati = new CountDownLatch(450);
        Set<String> destinatari = ConcurrentHashMap.newKeySet();
        posta.prima(inviata -> {
            String destinatario = inviata.destinatario();
            if (!destinatario.startsWith("csv-")) {
                return;
            }
            primoInvio.countDown();
            if (sbloccaSmtp.await(30, SECONDS) && attivazione.daAttivare(inviata.token()).isPresent()) {
                destinatari.add(destinatario);
                completati.countDown();
            }
        });

        var csv = new StringBuilder(INTESTAZIONE);
        for (int i = 1; i <= 450; i++) {
            csv.append(String.format(Locale.ROOT, "CSV-%d,OPT sintetica,napoli,csv-%d@picus.test%n", i, i));
        }
        try {
            var risposta = carica(csv.toString(), tokenCsrf());
            assertThat(risposta.statusCode()).isEqualTo(200);
            assertThat(primoInvio.await(5, SECONDS)).isTrue();
            var righe = json.readTree(risposta.body()).get("righe");
            assertThat(righe).hasSize(450);
            for (JsonNode riga : righe) {
                assertThat(riga.get("esito").asText()).isEqualTo("CREATA");
                assertThat(riga.get("motivi").get(0).asText()).startsWith("Invito di attivazione accodato.");
            }
            assertThat(jdbc.queryForObject("""
                    select count(*) from utenze_inviti_importazione_opt i
                      join utenze_account a on a.id = i.account_id
                     where a.email like 'csv-%'
                    """, Integer.class)).isEqualTo(450);
            assertThat(destinatari).isEmpty();
        } finally {
            sbloccaSmtp.countDown();
        }
        assertThat(completati.await(30, SECONDS)).isTrue();
        assertThat(destinatari).hasSize(450);

        var secondaImportazione = carica(csv.toString(), tokenCsrf());
        assertThat(secondaImportazione.statusCode()).isEqualTo(200);
        assertThat(json.readTree(secondaImportazione.body()).get("righe")).hasSize(450)
                .allSatisfy(riga -> assertThat(riga.get("esito").asText()).isEqualTo("INVARIATA"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void completaLInvitoCsvDopoLaConsegnaCondivisa(boolean simulato) throws Exception {
        String codice = simulato ? "CSV-INVITO-SIMULATO" : "CSV-INVITO-INVIATO";
        String email = simulato ? "invito-simulato@picus.test" : "invito-inviato@picus.test";
        posta.simulata(simulato);

        UUID account = importaOptPerReinvio(codice, email);

        verify(consegnaLink, timeout(5000)).consegna(argThat(dati -> email.equals(dati.emailDestinatario())));
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(invitiAccodati(account)).isZero());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 5})
    void respingeCsvTroppoGrandeConUnMessaggioLeggibile(int mebibyte) throws Exception {
        var risposta = carica(INTESTAZIONE + " ".repeat(mebibyte * 1024 * 1024), tokenCsrf());
        assertThat(risposta.statusCode()).isEqualTo(413);
        assertThat(risposta.headers().firstValue("Content-Type")).hasValueSatisfying(
                tipo -> assertThat(tipo).startsWith("application/json"));
        assertThat(json.readTree(risposta.body()).get("messaggio").asText()).contains("CSV", "1 MB");
    }

    @Test
    void riprovaUnInvitoGiaAccettatoSenzaInvalidareIlPrimoLink() throws Exception {
        String email = "interrotto@picus.test";
        var primaConsegna = new CountDownLatch(1);
        var secondaConsegna = new CountDownLatch(1);
        var primoToken = new AtomicReference<String>();
        var secondoToken = new AtomicReference<String>();
        posta.prima(inviata -> {
            if (!inviata.destinatario().equals(email)) {
                return;
            }
            String token = inviata.token();
            if (primoToken.compareAndSet(null, token)) {
                primaConsegna.countDown();
                throw new IllegalStateException("SMTP ha accettato il messaggio ma la conferma è andata persa");
            }
            secondoToken.set(token);
            secondaConsegna.countDown();
        });

        var risposta = carica(INTESTAZIONE + "INTERROTTA,OPT sintetica,napoli," + email + "\n", tokenCsrf());
        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(primaConsegna.await(5, SECONDS)).isTrue();
        assertThat(attivazione.daAttivare(primoToken.get()).isPresent()).isTrue();
        riprovaSubito(email);
        assertThat(secondaConsegna.await(5, SECONDS)).isTrue();
        assertThat(attivazione.daAttivare(secondoToken.get()).isPresent()).isTrue();
        assertThat(attivazione.daAttivare(primoToken.get()).isPresent()).isTrue();

        attivazione.attivaAccount(primoToken.get(), PASSWORD, SOLO_TERMINI);
        assertThat(attivazione.daAttivare(primoToken.get()).isPresent()).isFalse();
        assertThat(attivazione.daAttivare(secondoToken.get()).isPresent()).isFalse();
    }

    @Test
    void interrompeIRitentativiDopoCinqueErroriSmtp() throws Exception {
        String email = "rifiutato@picus.test";
        var tentativi = new LinkedBlockingQueue<Boolean>();
        posta.prima(inviata -> {
            if (inviata.destinatario().equals(email)) {
                tentativi.add(true);
                throw new IllegalStateException("SMTP rifiuta il destinatario");
            }
        });

        var risposta = carica(INTESTAZIONE + "RIFIUTATA,OPT sintetica,napoli," + email + "\n", tokenCsrf());
        assertThat(risposta.statusCode()).isEqualTo(200);

        assertThat(tentativi.poll(5, SECONDS)).as("primo tentativo, al commit").isTrue();
        for (int numero = 2; numero <= 5; numero++) {
            DatiSintetici.attendiQuiete();
            assertThat(tentativiInCoda(email)).as("tentativi registrati in coda").containsExactly(numero - 1);
            riprovaSubito(email);
            assertThat(tentativi.poll(5, SECONDS)).as("tentativo " + numero).isTrue();
        }
        DatiSintetici.attendiQuiete();
        assertThat(tentativiInCoda(email)).as("l'ultimo tentativo toglie la riga dalla coda").isEmpty();

        GiriInvitiOpt.esegui(contesto);
        DatiSintetici.attendiQuiete();
        assertThat(tentativi).as("nessun tentativo dopo il quinto").isEmpty();
    }

    @Test
    void unReinvioManualeFallitoLasciaRiprendereLInvitoCsv() throws Exception {
        String email = "reinvio-fallito@picus.test";
        var tentativi = new LinkedBlockingQueue<String>();
        var numero = new AtomicInteger();
        posta.prima(inviata -> {
            if (!inviata.destinatario().equals(email)) {
                return;
            }
            tentativi.add(inviata.token());
            if (numero.incrementAndGet() <= 2) {
                throw new IllegalStateException("Esito SMTP non confermato");
            }
        });

        UUID account = importaOptPerReinvio("REINVIO-FALLITO", email);
        String primoLinkCsv = tentativi.poll(5, SECONDS);
        assertThat(primoLinkCsv).isNotNull();
        assertThat(reinviaInvito(account).statusCode()).isEqualTo(502);
        assertThat(invitiAccodati(account)).isEqualTo(1);
        String linkManuale = tentativi.poll(5, SECONDS);
        assertThat(linkManuale).isNotNull();
        assertThat(attivazione.daAttivare(linkManuale).isPresent()).isFalse();

        riprovaSubito(email);
        String nuovoLinkCsv = tentativi.poll(5, SECONDS);
        assertThat(nuovoLinkCsv).isNotNull();
        assertThat(attivazione.daAttivare(nuovoLinkCsv).isPresent()).isTrue();
        assertThat(attivazione.daAttivare(primoLinkCsv).isPresent()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unReinvioManualeRiuscitoSostituisceLInvitoCsv(boolean simulato) throws Exception {
        String codice = simulato ? "REINVIO-SIMULATO" : "REINVIO-ACCETTATO";
        String email = simulato ? "reinvio-simulato@picus.test" : "reinvio-accettato@picus.test";
        posta.simulata(simulato);
        var tentativi = new LinkedBlockingQueue<String>();
        var numero = new AtomicInteger();
        posta.prima(inviata -> {
            if (!inviata.destinatario().equals(email)) {
                return;
            }
            tentativi.add(inviata.token());
            if (numero.incrementAndGet() == 1) {
                throw new IllegalStateException("Esito SMTP non confermato");
            }
        });

        UUID account = importaOptPerReinvio(codice, email);
        String linkCsv = tentativi.poll(5, SECONDS);
        assertThat(linkCsv).isNotNull();
        var risposta = reinviaInvito(account);
        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(json.readTree(risposta.body()).get("invitoInviato").asBoolean()).isEqualTo(!simulato);
        assertThat(invitiAccodati(account)).isZero();
        String linkManuale = tentativi.poll(5, SECONDS);
        assertThat(linkManuale).isNotNull();
        assertThat(attivazione.daAttivare(linkManuale).isPresent()).isTrue();
        assertThat(attivazione.daAttivare(linkCsv).isPresent()).isFalse();
    }

    private UUID importaOptPerReinvio(String codice, String email) throws Exception {
        String csv = INTESTAZIONE + codice + ",OPT sintetica,napoli," + email + "\n";
        assertThat(carica(csv, tokenCsrf()).statusCode()).isEqualTo(200);
        return jdbc.queryForObject("select id from utenze_account where email = ?", UUID.class, email);
    }

    private HttpResponse<String> reinviaInvito(UUID account) throws Exception {
        JsonNode csrf = tokenCsrf();
        return invia(richiesta("/api/opt/" + account + "/reinvia-invito")
                .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                .POST(HttpRequest.BodyPublishers.noBody()));
    }

    private int invitiAccodati(UUID account) {
        return jdbc.queryForObject("select count(*) from utenze_inviti_importazione_opt where account_id = ?",
                Integer.class, account);
    }

    /** Tentativi registrati per l'invito in coda dell'indirizzo; vuoto se la riga non c'è più. */
    private List<Integer> tentativiInCoda(String email) {
        return jdbc.queryForList("""
                select tentativi from utenze_inviti_importazione_opt
                 where account_id = (select id from utenze_account where email = ?)
                """, Integer.class, email);
    }

    /**
     * Rende subito disponibile l'invito in coda e lo consegna con un giro eseguito dal test, a giri in corso finiti,
     * invece di aspettare il controllo periodico. Se il controllo periodico lo prenota per primo, il tentativo parte
     * comunque, sul suo thread.
     */
    private void riprovaSubito(String email) {
        DatiSintetici.attendiQuiete();
        rendiDisponibile(email);
        GiriInvitiOpt.esegui(contesto);
    }

    private void rendiDisponibile(String email) {
        assertThat(jdbc.update("""
                update utenze_inviti_importazione_opt set disponibile_dal = current_timestamp
                 where account_id = (select id from utenze_account where email = ?)
                """, email)).isEqualTo(1);
    }

    @Test
    void richiedeCsrfAnchePerUnMultipart() throws Exception {
        var csv = INTESTAZIONE + "CSRF,OPT sintetica,napoli,csrf@picus.test\n";
        assertThat(carica(csv, null).statusCode()).isEqualTo(403);
        var risposta = carica(csv, tokenCsrf());
        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(json.readTree(risposta.body()).get("righe").get(0).get("esito").asText()).isEqualTo("CREATA");
    }

    private JsonNode tokenCsrf() throws Exception {
        var risposta = invia(richiesta("/api/auth/csrf").GET());
        assertThat(risposta.statusCode()).isEqualTo(200);
        return json.readTree(risposta.body());
    }

    private HttpResponse<String> carica(String csv, JsonNode csrf) throws Exception {
        String corpo = "--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"opt.csv\"\r\n"
                + "Content-Type: text/csv\r\n\r\n" + csv + "\r\n--" + BOUNDARY + "--\r\n";
        var richiesta = richiesta("/api/opt/importazioni")
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofString(corpo));
        if (csrf != null) {
            richiesta.header(csrf.get("headerName").asText(), csrf.get("token").asText());
        }
        return invia(richiesta);
    }

    private HttpRequest.Builder richiesta(String percorso) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + porta + percorso))
                .timeout(Duration.ofSeconds(20));
    }

    private HttpResponse<String> invia(HttpRequest.Builder richiesta) throws Exception {
        return client.send(richiesta.build(), HttpResponse.BodyHandlers.ofString());
    }
}
