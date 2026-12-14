package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.LockSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mail.MailParseException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.comunicazioni.interno.applicazione.GiriAvvisiEmail;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.ClientHttp.Csrf;
import it.unina.picus.shared.ClientHttp.SessioneAnonima;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.ScenarioAccessi.Account;

import jakarta.mail.Address;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/*
G1 della #324 (US-262): con la misurazione accesa e almeno 10 OPT misurabili, le email di accesso (attivazione,
reinvio del link, recupero della password, avviso di sicurezza dopo un cambio delle credenziali) non portano
l'immagine delle aperture né il collegamento alle preferenze email. Le email partono dalle rotte reali e passano
dall'adattatore SMTP vero (spring.mail.host di prova); il JavaMailSender di questa classe le trattiene in memoria
senza aprire connessioni, con tutti i destinatari. Controllo positivo nello stesso contesto: un avviso di
comunicazione a 10 OPT, catturato dalla stessa posta, porta l'immagine.
*/
@Tag("US-262")
@DisplayName("US-262 · G1 · Le email di accesso non sono misurate")
@Import(EmailAccessoSenzaMisurazioneBlackBoxTest.Configurazione.class)
@TestPropertySource(properties = "spring.mail.host=posta-g1.picus.test")
@Execution(ExecutionMode.SAME_THREAD)
class EmailAccessoSenzaMisurazioneBlackBoxTest extends BlackBoxPostgresTest {

    private static final Duration ATTESA_EMAIL = Duration.ofSeconds(20);
    private static final int MISURABILI = 10;

    /** Posta trattenuta del solo contesto di questa classe. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Configurazione {

        @Bean
        PostaTrattenuta postaTrattenutaG1() {
            return new PostaTrattenuta();
        }
    }

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private PostaTrattenuta posta;

    private ClientHttp http;
    private final Map<UUID, MockHttpSession> sessioni = new HashMap<>();
    private final Map<UUID, Csrf> token = new HashMap<>();
    private Account banco;
    private List<Account> misurabili;

    @BeforeEach
    void prepara() throws Exception {
        http = new ClientHttp(web);
        banco = scenario.banco();
        misurabili = new ArrayList<>();
        for (int i = 0; i < MISURABILI; i++) {
            misurabili.add(scenario.optRichiedente());
        }
        assertThat(json(api(banco, get("/api/comunicazioni/misurazione-aperture")), 200))
                .as("misurazione accesa").containsEntry("attiva", true);
    }

    @AfterEach
    void svuota() {
        posta.svuota();
    }

    @Test
    @DisplayName("G1 · Attivazione (OPT in attesa creata dal Banco): l'email non contiene /email/aperture/ né"
            + " preferenze-email")
    void attivazione() throws Exception {
        String email = indirizzo("attivazione");

        creaOptInAttesa(email);

        assertEmailDiAccesso(attendi(email, 1).getFirst());
    }

    @Test
    @DisplayName("G1 · Reinvio del link (OPT in attesa, POST /api/auth/attiva/reinvio): l'email non contiene"
            + " /email/aperture/ né preferenze-email")
    void reinvioDelLink() throws Exception {
        String email = indirizzo("reinvio");
        creaOptInAttesa(email);
        attendi(email, 1);

        MockHttpServletResponse risposta = anonima(post("/api/auth/attiva/reinvio"), "{\"email\":\"" + email + "\"}");
        assertThat(risposta.getStatus()).isEqualTo(200);

        assertEmailDiAccesso(attendi(email, 2).get(1));
    }

    @Test
    @DisplayName("G1 · Recupero password (OPT attiva e misurabile, POST /api/auth/recupera): l'email non contiene"
            + " /email/aperture/ né preferenze-email")
    void recuperoPassword() throws Exception {
        Account opt = misurabili.getFirst();

        MockHttpServletResponse risposta = anonima(post("/api/auth/recupera"), "{\"email\":\"" + opt.email() + "\"}");
        assertThat(risposta.getStatus()).isEqualTo(200);

        assertEmailDiAccesso(attendi(opt.email(), 1).getFirst());
    }

    @Test
    @DisplayName("G1 · Avviso di sicurezza dopo il cambio dell'email di accesso (OPT attiva e misurabile): l'email"
            + " non contiene /email/aperture/ né preferenze-email")
    void avvisoDiSicurezza() throws Exception {
        Account opt = misurabili.getFirst();

        json(api(banco, put("/api/opt/{id}/email", opt.id()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + indirizzo("nuova") + "\"}")), 200);

        assertEmailDiAccesso(attendi(opt.email(), 1).getFirst());
    }

    @Test
    @DisplayName("G1 · Controllo positivo: nello stesso contesto un avviso di comunicazione a 10 OPT misurabili porta"
            + " l'immagine")
    void controlloPositivoComunicazione() throws Exception {
        String ids = String.join(",", misurabili.stream().map(a -> "\"" + a.id() + "\"").toList());
        json(api(banco, post("/api/comunicazioni").contentType(MediaType.APPLICATION_JSON)
                .content("{\"titolo\":\"Avviso di prova G1\",\"contenuto\":\"Testo sintetico\","
                        + "\"destinatariTipo\":\"GRUPPO_OPT_E_OPERATORI\",\"gruppo\":[" + ids + "]}")), 201);
        DatiSintetici.attendiQuiete();
        GiriAvvisiEmail.esegui(web);

        for (Account opt : misurabili) {
            Trattenuta avviso = attendi(opt.email(), 1).getFirst();
            assertThat(avviso.html()).as("avviso passato dall'adattatore SMTP").isTrue();
            assertThat(avviso.testoCompleto()).contains("/email/aperture/", "preferenze-email");
        }
    }

    // ================================================================== supporto

    /** L'email è arrivata dall'adattatore SMTP reale (parte HTML) e nessuna sua parte nomina la misurazione. */
    private static void assertEmailDiAccesso(Trattenuta email) {
        assertThat(email.html()).as("parte HTML scritta dall'adattatore SMTP").isTrue();
        assertThat(email.testi()).isNotEmpty().allSatisfy(parte -> assertThat(parte)
                .doesNotContain("/email/aperture/").doesNotContain("preferenze-email"));
        assertThat(email.oggetto()).doesNotContain("/email/aperture/", "preferenze-email");
    }

    private void creaOptInAttesa(String email) throws Exception {
        String codice = "G1-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> creata = json(api(banco, post("/api/opt").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nome\":\"OPT di prova G1\",\"codiceStruttura\":\"" + codice + "\","
                        + "\"comune\":\"napoli\",\"email\":\"" + email + "\"}")), 201);
        assertThat(creata).containsEntry("invitoInviato", true);
    }

    /** Aspetta che l'indirizzo abbia ricevuto almeno {@code quante} email; altrimenti il test fallisce. */
    private List<Trattenuta> attendi(String indirizzo, int quante) {
        long scadenza = System.nanoTime() + ATTESA_EMAIL.toNanos();
        List<Trattenuta> ricevute = posta.per(indirizzo);
        while (ricevute.size() < quante && System.nanoTime() < scadenza) {
            LockSupport.parkNanos(Duration.ofMillis(50).toNanos());
            ricevute = posta.per(indirizzo);
        }
        assertThat(ricevute).as("email trattenute per il destinatario").hasSizeGreaterThanOrEqualTo(quante);
        return ricevute;
    }

    private static String indirizzo(String uso) {
        return "g1-" + uso + "-" + UUID.randomUUID() + "@picus.test";
    }

    private MockHttpServletResponse anonima(MockHttpServletRequestBuilder richiesta, String corpo) throws Exception {
        SessioneAnonima anonima = http.sessioneAnonima();
        return http.esegui(richiesta.session(anonima.sessione()).header(anonima.csrf().header(), anonima.csrf().token())
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).content(corpo));
    }

    private MockHttpServletResponse api(Account attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        richiesta.accept(MediaType.APPLICATION_JSON);
        MockHttpSession sessione = sessioni.computeIfAbsent(attore.id(), id -> accedi(attore));
        Csrf csrf = token.get(attore.id());
        if (csrf == null) {
            csrf = http.csrf(sessione);
            token.put(attore.id(), csrf);
        }
        return http.esegui(richiesta.session(sessione).header(csrf.header(), csrf.token()));
    }

    private MockHttpSession accedi(Account attore) {
        try {
            return http.accedi(attore);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, Object> json(MockHttpServletResponse risposta, int stato) throws Exception {
        String corpo = risposta.getContentAsString(StandardCharsets.UTF_8);
        assertThat(risposta.getStatus()).as(() -> "stato inatteso, corpo: " + corpo).isEqualTo(stato);
        return JsonPath.read(corpo, "$");
    }

    /**
     * Email trattenuta.
     *
     * @param destinatari tutti i destinatari della consegna ({@code To}, {@code Cc}, {@code Ccn})
     * @param oggetto oggetto
     * @param testi parti {@code text/*} decodificate
     */
    record Trattenuta(List<String> destinatari, String oggetto, List<String> testi) {

        boolean html() {
            return testi.stream().anyMatch(testo -> testo.contains("<html"));
        }

        String testoCompleto() {
            return oggetto + "\n" + String.join("\n", testi);
        }
    }

    /** JavaMailSender di prova: trattiene i messaggi invece di spedirli e non apre connessioni. */
    static final class PostaTrattenuta extends JavaMailSenderImpl {

        private final List<Trattenuta> trattenute = new CopyOnWriteArrayList<>();

        @Override
        protected void doSend(MimeMessage[] messaggi, Object[] originali) {
            for (MimeMessage messaggio : messaggi) {
                trattenute.add(leggi(messaggio));
            }
        }

        List<Trattenuta> per(String indirizzo) {
            return trattenute.stream().filter(t -> t.destinatari().stream().anyMatch(indirizzo::equalsIgnoreCase))
                    .toList();
        }

        void svuota() {
            trattenute.clear();
        }

        private static Trattenuta leggi(MimeMessage messaggio) {
            try {
                messaggio.saveChanges();
                List<String> destinatari = new ArrayList<>();
                Address[] tutti = messaggio.getAllRecipients();
                if (tutti != null) {
                    for (Address indirizzo : tutti) {
                        destinatari.add(indirizzo instanceof InternetAddress internet ? internet.getAddress()
                                : indirizzo.toString());
                    }
                }
                List<String> testi = new ArrayList<>();
                visita(messaggio, testi);
                return new Trattenuta(List.copyOf(destinatari), messaggio.getSubject(), List.copyOf(testi));
            } catch (MessagingException | IOException e) {
                throw new MailParseException("email non leggibile", e);
            }
        }

        private static void visita(Part parte, List<String> testi) throws MessagingException, IOException {
            Object contenuto = parte.getContent();
            if (contenuto instanceof Multipart multipart) {
                for (int i = 0; i < multipart.getCount(); i++) {
                    visita(multipart.getBodyPart(i), testi);
                }
            } else if (parte.isMimeType("text/*") && contenuto instanceof String testo) {
                testi.add(testo);
            }
        }
    }
}
