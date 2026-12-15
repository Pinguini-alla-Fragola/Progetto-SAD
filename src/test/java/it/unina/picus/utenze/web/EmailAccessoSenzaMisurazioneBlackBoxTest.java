package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.LockSupport;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.attoparser.dom.Element;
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
import it.unina.picus.shared.DocumentoHtml;
import it.unina.picus.shared.ScenarioAccessi.Account;

import jakarta.mail.Address;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/*
C4 della #324 (US-262, contratto della #680): le email di accesso (attivazione, reinvio del link, recupero della
password, avviso di sicurezza dopo un cambio delle credenziali) non contengono il link con da-email, che è solo degli
avvisi di comunicazioni e promemoria. Le email partono dalle rotte reali e passano dall'adattatore SMTP vero
(spring.mail.host di prova); il JavaMailSender di questa classe le trattiene in memoria senza aprire connessioni, con
tutti i destinatari. Controllo positivo nello stesso contesto: l'avviso di una comunicazione, catturato dalla stessa
posta, contiene il link. L'attivazione chiede solo i Termini, senza scelte sulla misurazione.
*/
@Tag("US-262")
@DisplayName("US-262 · C4 · Le email di accesso non portano il link misurato")
@Import(EmailAccessoSenzaMisurazioneBlackBoxTest.Configurazione.class)
@TestPropertySource(properties = "spring.mail.host=posta-g1.picus.test")
@Execution(ExecutionMode.SAME_THREAD)
class EmailAccessoSenzaMisurazioneBlackBoxTest extends BlackBoxPostgresTest {

    private static final Duration ATTESA_EMAIL = Duration.ofSeconds(20);
    private static final String PARAMETRO = "da-email";
    private static final Pattern TOKEN = Pattern.compile("#token=([^\"'\\s<>]+)");
    private static final Pattern MISURAZIONE = Pattern.compile("(?i)misur|apertur|tracci|pixel");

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

    @BeforeEach
    void prepara() {
        http = new ClientHttp(web);
        banco = scenario.banco();
    }

    @AfterEach
    void svuota() {
        posta.svuota();
    }

    @Test
    @DisplayName("C4 · Attivazione (OPT in attesa creata dal Banco): l'email non contiene da-email; la verifica del"
            + " link e la pagina chiedono solo i Termini")
    void attivazione() throws Exception {
        String email = indirizzo("attivazione");

        creaOptInAttesa(email);

        Trattenuta attivazione = attendi(email, 1).getFirst();
        assertEmailDiAccesso(attivazione);

        // Solo i Termini: chiavi e controlli aggiuntivi sono ammessi, purché nessuno riguardi misurazione o aperture.
        Matcher link = TOKEN.matcher(attivazione.testoCompleto());
        assertThat(link.find()).as("link di attivazione con il token").isTrue();
        String tokenLink = URLDecoder.decode(link.group(1), StandardCharsets.UTF_8);
        Map<String, Object> verifica = json(anonima(post("/api/auth/attiva/verifica"),
                "{\"token\":\"" + tokenLink + "\"}"), 200);
        assertThat(verifica).containsEntry("valido", true).containsKeys("consensiRichiesti", "versioneTermini");
        assertThat(verifica.keySet()).as("nessuna chiave sulla misurazione o sulle aperture")
                .noneMatch(chiave -> MISURAZIONE.matcher(chiave).find());
        // consensiRichiesti è un booleano (true: la pagina mostra i Termini con la casella); l'unico testo da accettare
        // di cui la verifica dà la versione sono i Termini.
        assertThat(verifica).containsEntry("consensiRichiesti", true);
        assertThat(verifica.keySet()).filteredOn(chiave -> chiave.startsWith("versione"))
                .containsExactly("versioneTermini");
        assertThat((String) verifica.get("versioneTermini")).isNotBlank();

        MockHttpServletResponse paginaAttiva = http.esegui(get("/attiva").accept(MediaType.TEXT_HTML));
        assertThat(paginaAttiva.getStatus()).isEqualTo(200);
        DocumentoHtml pagina = DocumentoHtml.di(paginaAttiva.getContentAsString(StandardCharsets.UTF_8));
        List<Element> caselle = pagina.tutti("input").stream()
                .filter(input -> "checkbox".equals(input.getAttributeValue("type"))).toList();
        assertThat(caselle).as("casella dei Termini")
                .filteredOn(casella -> "accetta-termini".equals(casella.getAttributeValue("id"))).singleElement().satisfies(termini -> {
                    assertThat(termini.hasAttribute("required")).as("obbligatoria").isTrue();
                    assertThat(termini.hasAttribute("checked")).as("inizialmente deselezionata").isFalse();
                });
        assertThat(caselle).as("nessuna casella sulla misurazione").noneMatch(casella -> Stream.of("id", "name",
                "aria-label", "aria-describedby").map(casella::getAttributeValue)
                .anyMatch(valore -> valore != null && MISURAZIONE.matcher(valore).find()));
        assertThat(pagina.tutti("label")).as("nessuna etichetta di casella sulla misurazione")
                .filteredOn(etichetta -> DocumentoHtml.dentro(etichetta, "input").stream()
                        .anyMatch(input -> "checkbox".equals(input.getAttributeValue("type"))))
                .noneMatch(etichetta -> MISURAZIONE.matcher(DocumentoHtml.testo(etichetta)).find());
        json(anonima(post("/api/auth/attiva/conferma"), "{\"token\":\"" + tokenLink + "\",\"nuovaPassword\":"
                + "\"Lume-Sereno-4821!\",\"accettaTermini\":true,\"versioneTermini\":\""
                + verifica.get("versioneTermini") + "\"}"), 200);
    }

    @Test
    @DisplayName("C4 · Reinvio del link (OPT in attesa, POST /api/auth/attiva/reinvio): l'email non contiene da-email")
    void reinvioDelLink() throws Exception {
        String email = indirizzo("reinvio");
        creaOptInAttesa(email);
        attendi(email, 1);

        MockHttpServletResponse risposta = anonima(post("/api/auth/attiva/reinvio"), "{\"email\":\"" + email + "\"}");
        assertThat(risposta.getStatus()).isEqualTo(200);

        assertEmailDiAccesso(attendi(email, 2).get(1));
    }

    @Test
    @DisplayName("C4 · Recupero password (OPT attiva, POST /api/auth/recupera): l'email non contiene da-email")
    void recuperoPassword() throws Exception {
        Account opt = scenario.optRichiedente();

        MockHttpServletResponse risposta = anonima(post("/api/auth/recupera"), "{\"email\":\"" + opt.email() + "\"}");
        assertThat(risposta.getStatus()).isEqualTo(200);

        assertEmailDiAccesso(attendi(opt.email(), 1).getFirst());
    }

    @Test
    @DisplayName("C4 · Avviso di sicurezza dopo il cambio dell'email di accesso (OPT attiva): l'email non contiene"
            + " da-email")
    void avvisoDiSicurezza() throws Exception {
        Account opt = scenario.optRichiedente();

        json(api(banco, put("/api/opt/{id}/email", opt.id()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + indirizzo("nuova") + "\"}")), 200);

        assertEmailDiAccesso(attendi(opt.email(), 1).getFirst());
    }

    @Test
    @DisplayName("C4 · Controllo positivo: nello stesso contesto l'avviso di una comunicazione contiene da-email")
    void controlloPositivoComunicazione() throws Exception {
        List<Account> gruppo = List.of(scenario.optRichiedente(), scenario.optRichiedente());
        String ids = String.join(",", gruppo.stream().map(a -> "\"" + a.id() + "\"").toList());
        json(api(banco, post("/api/comunicazioni").contentType(MediaType.APPLICATION_JSON)
                .content("{\"titolo\":\"Avviso di prova C4\",\"contenuto\":\"Testo sintetico\","
                        + "\"destinatariTipo\":\"GRUPPO_OPT\",\"gruppo\":[" + ids + "]}")), 201);
        DatiSintetici.attendiQuiete();
        GiriAvvisiEmail.esegui(web);

        for (Account opt : gruppo) {
            Trattenuta avviso = attendi(opt.email(), 1).getFirst();
            assertThat(avviso.html()).as("avviso passato dall'adattatore SMTP").isTrue();
            assertThat(avviso.testoCompleto()).contains(PARAMETRO + "=");
        }
    }

    // ================================================================== supporto

    /** L'email è arrivata dall'adattatore SMTP reale (parte HTML) e nessuna sua parte contiene il link misurato. */
    private static void assertEmailDiAccesso(Trattenuta email) {
        assertThat(email.html()).as("parte HTML scritta dall'adattatore SMTP").isTrue();
        assertThat(email.testi()).isNotEmpty().allSatisfy(parte -> assertThat(parte).doesNotContain(PARAMETRO));
        assertThat(email.oggetto()).doesNotContain(PARAMETRO);
    }

    private void creaOptInAttesa(String email) throws Exception {
        String codice = "C4-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> creata = json(api(banco, post("/api/opt").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nome\":\"OPT di prova C4\",\"codiceStruttura\":\"" + codice + "\","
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
        return "c4-" + uso + "-" + UUID.randomUUID() + "@picus.test";
    }

    private MockHttpServletResponse anonima(MockHttpServletRequestBuilder richiesta, String corpo) throws Exception {
        SessioneAnonima anonima = http.sessioneAnonima();
        return http.esegui(richiesta.session(anonima.sessione()).header(anonima.csrf().header(), anonima.csrf().token())
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).content(corpo));
    }

    private MockHttpServletResponse api(Account attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        richiesta.accept(MediaType.APPLICATION_JSON);
        MockHttpSession sessione = sessioni.get(attore.id());
        if (sessione == null) {
            sessione = http.accedi(attore);
            sessioni.put(attore.id(), sessione);
        }
        Csrf csrf = token.get(attore.id());
        if (csrf == null) {
            csrf = http.csrf(sessione);
            token.put(attore.id(), csrf);
        }
        return http.esegui(richiesta.session(sessione).header(csrf.header(), csrf.token()));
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
