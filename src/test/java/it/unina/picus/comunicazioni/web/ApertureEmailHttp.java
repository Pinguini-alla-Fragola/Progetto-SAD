package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
import it.unina.picus.shared.ScenarioAccessi;
import it.unina.picus.shared.ScenarioAccessi.Account;

/**
 * Supporto HTTP delle prove black box della #262 (tag {@code US-262}): tutto passa dalle rotte pubbliche, con la
 * posta di prova delle comunicazioni e l'orologio di prova della suite #261 presi come bean del contesto.
 *
 * <p>Le classi che lo usano dichiarano lo stesso contesto ({@link #POSTA_US262}), distinto da quello delle altre
 * suite: così l'orologio, che va solo avanti, può portarsi su un mese riservato a ogni prova senza spostare il tempo
 * di chi non lo usa. Ogni prova crea i propri account e legge solo il proprio mese o il proprio codice.</p>
 */
final class ApertureEmailHttp {

    /** Valore di {@code spring.mail.host} delle classi US-262: sceglie l'adattatore SMTP e separa il contesto. */
    static final String POSTA_US262 = "spring.mail.host=posta-us262.picus.test";

    static final String IMPOSTAZIONE = "/api/comunicazioni/misurazione-aperture";
    static final String RIEPILOGO = "/api/comunicazioni/aperture-email";
    static final String LETTURA = "/api/comunicazioni/lettura";
    static final String PIXEL = "/email/aperture/{codice}";

    /** Soglia del modello della #262: almeno 10 destinatari misurabili, almeno 10 invii riusciti. */
    static final int SOGLIA = 10;

    /** Finestra del modello della #262, fine esclusa. */
    static final Duration FINESTRA = Duration.ofHours(168);

    static final ZoneId ROMA = ZoneId.of("Europe/Rome");

    private static final Pattern IMMAGINE = Pattern.compile("https?://[^\"'\\s<>]*/email/aperture/([A-Za-z0-9_-]{43})");
    private static final DateTimeFormatter MESE = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final int GIRI_MASSIMI = 5;
    private static final SecureRandom CASO = new SecureRandom();

    private final WebApplicationContext web;
    private final ScenarioAccessi scenario;
    private final PostaDiProvaAvvisi posta;
    private final OrologioDiProva orologio;
    private final ClientHttp http;
    private final Map<UUID, MockHttpSession> sessioni = new HashMap<>();
    private final Map<UUID, Csrf> token = new HashMap<>();

    ApertureEmailHttp(WebApplicationContext web, ScenarioAccessi scenario, PostaDiProvaAvvisi posta,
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

    // ================================================================== account e richieste

    /** {@return {@code quanti} OPT attive, nuove e non escluse dalla misurazione} */
    List<Account> misurabili(int quanti) {
        List<Account> gruppo = new ArrayList<>();
        for (int i = 0; i < quanti; i++) {
            gruppo.add(scenario.optRichiedente());
        }
        return gruppo;
    }

    /** Richiesta API con la sessione dell'account e, per i comandi, il suo token CSRF. */
    MockHttpServletResponse api(Account attore, MockHttpServletRequestBuilder richiesta) throws Exception {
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

    /** Primo invio di una comunicazione o di un promemoria al gruppo, dalla rotta del Banco. */
    UUID invia(Account banco, List<Account> gruppo, String genere) throws Exception {
        String ids = String.join(",", gruppo.stream().map(account -> "\"" + account.id() + "\"").toList());
        String corpo = "{\"titolo\":\"Avviso di prova US-262\",\"contenuto\":\"Testo sintetico di prova\","
                + "\"destinatariTipo\":\"GRUPPO_OPT_E_OPERATORI\",\"gruppo\":[" + ids + "],"
                + "\"genere\":\"" + genere + "\"}";
        MockHttpServletResponse risposta = api(banco, post("/api/comunicazioni")
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
        return UUID.fromString((String) json(risposta, 201).get("id"));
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

    /** Un giro esplicito di consegna, per i nuovi tentativi già dovuti. */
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

    List<Email> ricevute(Account destinatario) {
        return posta.per(destinatario.email());
    }

    PostaDiProvaAvvisi posta() {
        return posta;
    }

    /** {@return il codice dell'immagine dell'email, se una sua parte la contiene} */
    static Optional<String> codice(Email email) {
        for (String testo : email.testi()) {
            Matcher immagine = IMMAGINE.matcher(testo);
            if (immagine.find()) {
                return Optional.of(immagine.group(1));
            }
        }
        return Optional.empty();
    }

    /** {@return vero se nessuna parte dell'email nomina l'immagine o le preferenze email} */
    static boolean senzaMisurazione(Email email) {
        return email.testi().stream().noneMatch(t -> t.contains("/email/aperture/") || t.contains("preferenze-email"));
    }

    /** {@return il codice comune che l'invio numero {@code ordine} (da 1) ha portato a tutti i destinatari} */
    String codiceComune(List<Account> destinatari, int ordine) {
        List<String> codici = destinatari.stream().map(d -> {
            List<Email> email = ricevute(d);
            assertThat(email).as("email di " + d.email()).hasSizeGreaterThanOrEqualTo(ordine);
            return codice(email.get(ordine - 1)).orElseThrow(() -> new AssertionError(
                    "l'email n. " + ordine + " di " + d.email() + " non ha l'immagine"));
        }).distinct().toList();
        assertThat(codici).as("un solo codice per campagna").hasSize(1);
        return codici.getFirst();
    }

    /** {@return un codice inventato con la stessa forma di quelli veri: 32 byte in Base64 per URL} */
    static String codiceInventato() {
        byte[] casuali = new byte[32];
        CASO.nextBytes(casuali);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(casuali);
    }

    // ================================================================== pixel

    /** Carica l'immagine senza sessione e verifica la risposta: sempre 200 con la GIF, mai in cache. */
    MockHttpServletResponse pixel(String codice) throws Exception {
        return pixel(get(PIXEL, codice));
    }

    /** Come {@link #pixel(String)}, con una richiesta già preparata (per esempio con intestazioni proprie). */
    MockHttpServletResponse pixel(MockHttpServletRequestBuilder richiesta) throws Exception {
        MockHttpServletResponse risposta = http.esegui(richiesta);
        assertThat(risposta.getStatus()).isEqualTo(200);
        assertThat(risposta.getContentType()).isEqualTo(MediaType.IMAGE_GIF_VALUE);
        assertThat(new String(risposta.getContentAsByteArray(), StandardCharsets.ISO_8859_1)).startsWith("GIF89a");
        return risposta;
    }

    // ================================================================== impostazioni del Banco

    /** Accende o spegne la misurazione con la versione appena letta. */
    void interruttore(Account banco, boolean attiva) throws Exception {
        Number versione = (Number) json(api(banco, get(IMPOSTAZIONE)), 200).get("versioneRecord");
        Map<String, Object> esito = json(api(banco, put(IMPOSTAZIONE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"attiva\":" + attiva + ",\"versioneRecord\":" + versione + "}")), 200);
        assertThat(esito).containsEntry("attiva", attiva);
    }

    boolean misurazioneAttiva(Account banco) throws Exception {
        return (Boolean) json(api(banco, get(IMPOSTAZIONE)), 200).get("attiva");
    }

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

    // ================================================================== riepilogo

    Map<String, Object> riepilogo(Account banco) throws Exception {
        return json(api(banco, get(RIEPILOGO)), 200);
    }

    @SuppressWarnings("unchecked")
    static Optional<Map<String, Object>> gruppo(Map<String, Object> riepilogo, LocalDate mese, String genere) {
        return ((List<Map<String, Object>>) riepilogo.get("gruppi")).stream()
                .filter(g -> MESE.format(mese).equals(g.get("mese")) && genere.equals(g.get("genere")))
                .findFirst();
    }

    Map<String, Object> gruppoPresente(Account banco, LocalDate mese, String genere) throws Exception {
        Map<String, Object> riepilogo = riepilogo(banco);
        return gruppo(riepilogo, mese, genere).orElseThrow(() -> new AssertionError(
                "gruppo " + MESE.format(mese) + " " + genere + " assente: " + riepilogo));
    }

    // ================================================================== orologio della suite

    Instant ora() {
        return orologio.instant();
    }

    /**
     * Porta l'orologio della suite all'istante indicato, che deve essere nel suo futuro. Le sessioni aperte prima
     * possono superare la durata massima con il salto: il prossimo comando riaccede.
     */
    void portaA(Instant istante) {
        Duration passo = Duration.between(orologio.instant(), istante);
        assertThat(passo).as("l'orologio della suite va solo avanti").isPositive();
        avanza(passo);
    }

    void avanza(Duration durata) {
        orologio.avanza(durata);
        sessioni.clear();
        token.clear();
    }

    /**
     * Riserva alla prova un mese che nessuna prova del contesto ha ancora usato: l'orologio va al primo giorno del
     * mese successivo, ora di Roma. I mesi usati prima restano indietro perché l'orologio non torna mai indietro.
     *
     * @return il primo giorno del mese riservato
     */
    LocalDate riservaMese() {
        LocalDate mese = primoMeseLibero();
        portaA(mese.atTime(10, 0).atZone(ROMA).toInstant());
        return mese;
    }

    /** {@return il primo giorno del mese che segue quello corrente dell'orologio, ora di Roma} */
    LocalDate primoMeseLibero() {
        ZonedDateTime adesso = orologio.instant().atZone(ROMA);
        return adesso.toLocalDate().withDayOfMonth(1).plusMonths(1);
    }
}
