package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.attoparser.dom.Element;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.comunicazioni.interno.applicazione.GiriAvvisiEmail;
import it.unina.picus.comunicazioni.web.PostaDiProvaAvvisi.Email;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.ClientHttp.Csrf;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.DocumentoHtml;
import it.unina.picus.shared.ScenarioAccessi;
import it.unina.picus.shared.ScenarioAccessi.Account;

/**
 * Supporto HTTP delle prove black box dei clic sulle email (#262 dopo la #680, tag {@code US-262}): tutto passa dalle
 * rotte pubbliche, con la posta di prova delle comunicazioni e l'orologio di prova della suite #261 presi come bean
 * del contesto.
 *
 * <p>Le classi che lo usano dichiarano lo stesso contesto ({@link #POSTA_US262}), distinto da quello delle altre
 * suite: l'orologio, che va solo avanti, serve a esaurire i tentativi di consegna e ai ritenti, senza spostare il tempo
 * di chi non lo usa. Ogni prova isola i propri dati: account nuovi e un titolo univoco, che il riepilogo filtra con
 * {@code testo}.</p>
 */
final class ClicEmailHttp {

    /** Valore di {@code spring.mail.host} delle classi US-262: sceglie l'adattatore SMTP e separa il contesto. */
    static final String POSTA_US262 = "spring.mail.host=posta-us262.picus.test";

    static final String RIEPILOGO = "/api/comunicazioni/riepilogo-lettura";
    static final String LETTURA = "/api/comunicazioni/lettura";

    /** Indirizzo del pulsante: pagina della comunicazione con il codice di 64 cifre esadecimali. */
    private static final Pattern LINK =
            Pattern.compile("https?://[^/]+/comunicazioni/([0-9a-f-]{36})\\?da-email=([0-9a-f]{64})");
    private static final int GIRI_MASSIMI = 5;

    private final WebApplicationContext web;
    private final ScenarioAccessi scenario;
    private final PostaDiProvaAvvisi posta;
    private final OrologioDiProva orologio;
    private final ClientHttp http;
    private final Map<UUID, MockHttpSession> sessioni = new HashMap<>();
    private final Map<UUID, Csrf> token = new HashMap<>();

    ClicEmailHttp(WebApplicationContext web, ScenarioAccessi scenario, PostaDiProvaAvvisi posta,
            OrologioDiProva orologio) {
        this.web = web;
        this.scenario = scenario;
        this.posta = posta;
        this.orologio = orologio;
        this.http = new ClientHttp(web);
    }

    ClientHttp http() {
        return http;
    }

    /** {@return un titolo univoco: la sua parola finale isola la prova nella ricerca del riepilogo} */
    static String titolo(String caso) {
        return "Avviso " + caso + " " + parola();
    }

    /** {@return la parola univoca del titolo} */
    static String parolaDi(String titolo) {
        return titolo.substring(titolo.lastIndexOf(' ') + 1);
    }

    private static String parola() {
        return "us262x" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    // ================================================================== account e richieste

    /** {@return {@code quante} OPT attive e nuove} */
    List<Account> opt(int quante) {
        List<Account> gruppo = new ArrayList<>();
        for (int i = 0; i < quante; i++) {
            gruppo.add(scenario.optRichiedente());
        }
        return gruppo;
    }

    /** Richiesta con la sessione dell'account e, per i comandi, il suo token CSRF. */
    MockHttpServletResponse come(Account attore, MockHttpServletRequestBuilder richiesta) throws Exception {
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

    MockHttpServletResponse api(Account attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        return come(attore, richiesta.accept(MediaType.APPLICATION_JSON));
    }

    static Map<String, Object> json(MockHttpServletResponse risposta, int stato) throws Exception {
        String corpo = risposta.getContentAsString(StandardCharsets.UTF_8);
        assertThat(risposta.getStatus()).as(() -> "stato inatteso, corpo: " + corpo).isEqualTo(stato);
        return JsonPath.read(corpo, "$");
    }

    static List<Map<String, Object>> elenco(MockHttpServletResponse risposta, int stato) throws Exception {
        String corpo = risposta.getContentAsString(StandardCharsets.UTF_8);
        assertThat(risposta.getStatus()).as(() -> "stato inatteso, corpo: " + corpo).isEqualTo(stato);
        return JsonPath.read(corpo, "$");
    }

    // ================================================================== invio e consegna

    /** Primo invio di una comunicazione o di un promemoria a un gruppo, dalla rotta del Banco. */
    UUID invia(Account banco, String titolo, String genere, String destinatariTipo, List<Account> gruppo)
            throws Exception {
        String ids = String.join(",", gruppo.stream().map(account -> "\"" + account.id() + "\"").toList());
        String corpo = "{\"titolo\":\"" + titolo + "\",\"contenuto\":\"Testo sintetico di prova\","
                + "\"destinatariTipo\":\"" + destinatariTipo + "\",\"gruppo\":[" + ids + "],"
                + "\"genere\":\"" + genere + "\"}";
        MockHttpServletResponse risposta = api(banco, post("/api/comunicazioni")
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
        return UUID.fromString((String) json(risposta, 201).get("id"));
    }

    UUID invia(Account banco, String titolo, List<Account> gruppo) throws Exception {
        return invia(banco, titolo, "COMUNICAZIONE", "GRUPPO_OPT_E_OPERATORI", gruppo);
    }

    /** Sollecito a tutti i non confermati: {@return quanti lo ricevono} */
    int sollecita(Account banco, UUID comunicazione) throws Exception {
        return (Integer) json(api(banco, post("/api/comunicazioni/{id}/sollecito", comunicazione)), 200)
                .get("sollecitati");
    }

    /** Giri espliciti di consegna finché ogni destinatario non ha ricevuto {@code email} email, o fallisce. */
    void attendiEmail(List<Account> destinatari, int email) {
        DatiSintetici.attendiQuiete();
        for (int giri = 0; !destinatari.stream().allMatch(d -> ricevute(d).size() >= email); giri++) {
            assertThat(giri).as("email non consegnate dopo %d giri", GIRI_MASSIMI).isLessThan(GIRI_MASSIMI);
            GiriAvvisiEmail.esegui(web);
        }
        DatiSintetici.attendiQuiete();
    }

    /** Un giro esplicito di consegna, per i tentativi già dovuti. */
    void giro() {
        DatiSintetici.attendiQuiete();
        GiriAvvisiEmail.esegui(web);
        DatiSintetici.attendiQuiete();
    }

    /** {@return gli stati degli avvisi email della comunicazione, uno per destinatario} */
    List<String> statiAvvisi(Account banco, UUID comunicazione) throws Exception {
        return elenco(api(banco, get("/api/comunicazioni/{id}/avvisi-email", comunicazione)), 200).stream()
                .map(avviso -> (String) avviso.get("stato")).toList();
    }

    /**
     * Esaurisce i tentativi degli avvisi rifiutati dalla posta: l'orologio scavalca le attese fra i tentativi
     * finché nessun avviso della comunicazione resta in coda.
     */
    void esaurisciTentativi(Account banco, UUID comunicazione) throws Exception {
        for (int passi = 0; statiAvvisi(banco, comunicazione).contains("IN_CODA"); passi++) {
            assertThat(passi).as("avvisi ancora in coda").isLessThan(10);
            avanza(Duration.ofMinutes(20));
            giro();
        }
    }

    List<Email> ricevute(Account destinatario) {
        return posta.per(destinatario.email());
    }

    PostaDiProvaAvvisi posta() {
        return posta;
    }

    // ================================================================== link del pulsante

    /**
     * Indirizzo del pulsante, letto dall'attributo {@code href} dell'unico elemento {@code <a>} con classe
     * {@code pulsante} nella parte HTML dell'email.
     */
    static String hrefPulsante(Email email) {
        List<String> html = email.testi().stream().filter(testo -> testo.contains("<html")).toList();
        assertThat(html).as("una sola parte HTML").hasSize(1);
        List<Element> pulsanti = DocumentoHtml.di(html.getFirst()).conClasse("pulsante").stream()
                .filter(elemento -> elemento.elementNameMatches("a")).toList();
        assertThat(pulsanti).as("un solo pulsante nella parte HTML").hasSize(1);
        String href = pulsanti.getFirst().getAttributeValue("href");
        assertThat(href).as("href del pulsante").isNotBlank();
        return href;
    }

    /** {@return il codice del pulsante dell'email, dopo aver verificato che punti alla comunicazione} */
    static String codice(Email email, UUID comunicazione) {
        Matcher link = LINK.matcher(hrefPulsante(email));
        assertThat(link.matches()).as("forma del link del pulsante: " + hrefPulsante(email)).isTrue();
        assertThat(link.group(1)).isEqualTo(comunicazione.toString());
        return link.group(2);
    }

    /** {@return il codice dell'email numero {@code ordine} (da 1) ricevuta dal destinatario} */
    String codice(Account destinatario, UUID comunicazione, int ordine) {
        List<Email> email = ricevute(destinatario);
        assertThat(email).as("email di " + destinatario.email()).hasSizeGreaterThanOrEqualTo(ordine);
        return codice(email.get(ordine - 1), comunicazione);
    }

    /** Apre il link del pulsante con la sessione dell'account. */
    MockHttpServletResponse clic(Account attore, UUID comunicazione, String codice) throws Exception {
        return come(attore, get("/comunicazioni/{id}", comunicazione).param("da-email", codice)
                .accept(MediaType.TEXT_HTML));
    }

    /** Il clic risponde con il ritorno all'indirizzo della comunicazione senza codice. */
    static void assertRitornoSenzaCodice(MockHttpServletResponse risposta, UUID comunicazione) {
        assertThat(risposta.getStatus()).as("redirect").isEqualTo(302);
        assertThat(risposta.getRedirectedUrl()).isEqualTo("/comunicazioni/" + comunicazione);
    }

    // ================================================================== impostazioni e riepilogo

    /** Sceglie come si conferma la lettura: all'apertura della pagina o con il pulsante. */
    void lettura(Account banco, boolean allApertura) throws Exception {
        Number versione = (Number) json(api(banco, get(LETTURA)), 200).get("versioneRecord");
        Map<String, Object> esito = json(api(banco, put(LETTURA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"confermaAllApertura\":" + allApertura + ",\"versioneRecord\":" + versione + "}")), 200);
        assertThat(esito).containsEntry("confermaAllApertura", allApertura);
    }

    boolean letturaAllApertura(Account banco) throws Exception {
        return (Boolean) json(api(banco, get(LETTURA)), 200).get("confermaAllApertura");
    }

    /** Riepilogo della lettura con i parametri indicati, già codificati. */
    Map<String, Object> riepilogo(Account banco, String parametri) throws Exception {
        return json(api(banco, get(RIEPILOGO + (parametri.isEmpty() ? "" : "?" + parametri))), 200);
    }

    /** {@return la riga della comunicazione nel riepilogo filtrato con la parola univoca del suo titolo} */
    @SuppressWarnings("unchecked")
    Map<String, Object> riga(Account banco, String titolo, UUID comunicazione) throws Exception {
        Map<String, Object> pagina = riepilogo(banco, "testo=" + parolaDi(titolo));
        List<Map<String, Object>> righe = (List<Map<String, Object>>) pagina.get("elementi");
        return righe.stream().filter(r -> comunicazione.toString().equals(r.get("id"))).findFirst()
                .orElseThrow(() -> new AssertionError("comunicazione assente dal riepilogo: " + pagina));
    }

    // ================================================================== orologio della suite

    /** {@return il mese corrente dell'orologio della suite, ora di Roma, nella forma {@code 2026-12}} */
    String meseCorrente() {
        return java.time.YearMonth.from(orologio.instant().atZone(java.time.ZoneId.of("Europe/Rome"))).toString();
    }

    /** Avanza l'orologio della suite; le sessioni aperte prima possono essere scadute e si riapriranno. */
    void avanza(Duration durata) {
        orologio.avanza(durata);
        sessioni.clear();
        token.clear();
    }
}
