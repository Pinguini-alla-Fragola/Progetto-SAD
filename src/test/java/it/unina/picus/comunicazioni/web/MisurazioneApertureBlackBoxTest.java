package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.comunicazioni.interno.applicazione.GiriAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAperture;
import it.unina.picus.comunicazioni.web.PostaDiProvaAvvisi.Email;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.ClientHttp.Csrf;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/*
Misurazione delle aperture via HTTP (#262, #322, #323), nello stesso contesto della suite degli avvisi email (#261):
posta di prova al posto del server SMTP e orologio di prova. L'interruttore del Banco nasce acceso e l'immagine, uguale
per tutti i destinatari dello stesso invio, finisce solo nella parte HTML degli avvisi di chi non si è escluso dal
profilo, e solo negli invii con almeno 10 destinatari misurabili; si carica senza sessione, risponde sempre con la
stessa immagine e conta ogni caricamento. Impostazione e riepilogo sono del solo Banco; il riepilogo dà subito i
totali, ma solo degli invii con almeno 10 email.
*/
@Tag("issue-322")
@Tag("issue-323")
@DisplayName("Misurazione delle aperture delle email via HTTP")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = "spring.mail.host=posta.picus.test")
@Execution(ExecutionMode.SAME_THREAD)
class MisurazioneApertureBlackBoxTest extends BlackBoxPostgresTest {

    private static final String IMPOSTAZIONE = "/api/comunicazioni/misurazione-aperture";
    private static final String RIEPILOGO = "/api/comunicazioni/aperture-email";
    private static final String CONSENSI = "/api/account/consensi";
    private static final String CONSENSO = "/api/account/consensi/misurazione";
    private static final Pattern IMMAGINE = Pattern.compile("https?://[^\"'\\s<>]*/email/aperture/([A-Za-z0-9_-]{43})");
    private static final DateTimeFormatter MESE = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final int GIRI_MASSIMI = 5;

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private PostaDiProvaAvvisi posta;

    @Autowired
    private OrologioDiProva orologio;

    @Autowired
    private JdbcTemplate jdbc;

    private ClientHttp http;
    private final Map<UUID, MockHttpSession> sessioni = new HashMap<>();
    private final Map<UUID, Csrf> token = new HashMap<>();
    private LocalDate meseCorrente;

    @BeforeEach
    void preparaClient() {
        http = new ClientHttp(web);
        sessioni.clear();
        token.clear();
        meseCorrente = RegoleAperture.meseDi(orologio.instant());
    }

    /** L'interruttore torna acceso e le campagne inserite dal test escono: le altre classi partono dalle migrazioni. */
    @AfterEach
    void ripristina() {
        jdbc.update("update comunicazioni_impostazioni_misurazione set attiva = true");
        jdbc.update("delete from comunicazioni_aperture_campagne where mese < ?", Date.valueOf(meseCorrente));
        posta.ripristinaTutti();
    }

    @Test
    @DisplayName("Senza scelte l'email è misurata, con la stessa immagine per tutti; chi si è escluso non la riceve")
    void emailMisurataDiDefault() throws Exception {
        Account banco = scenario.banco();
        Account opt = scenario.optRichiedente();
        Account escluso = scenario.optRichiedente();
        Account operatore = scenario.operatore(TipoErogatore.INTERNO_BANCO);
        escludi(escluso);
        List<Account> gruppo = new ArrayList<>(List.of(opt, escluso, operatore));
        for (int i = 2; i < RegoleAperture.SOGLIA_EMAIL; i++) {
            gruppo.add(scenario.optRichiedente());
        }

        UUID id = invia(banco, gruppo);
        attendiInviati(banco, id, gruppo.size());

        Email misurata = unica(opt);
        String html = html(misurata);
        Matcher immagine = IMMAGINE.matcher(html);
        assertThat(immagine.find()).as("immagine nella parte HTML").isTrue();
        String codice = immagine.group(1);
        assertThat(immagine.group()).doesNotContain(opt.email(), opt.id().toString());
        assertThat(html).contains("/account/preferenze-email", "uguale per tutti i destinatari");
        assertThat(misurata.testi()).filteredOn(testo -> !testo.contains("<html")).isNotEmpty()
                .allSatisfy(testo -> assertThat(testo).doesNotContain("/email/aperture/", "preferenze-email"));
        assertThat(String.join("\n", unica(escluso).testi())).doesNotContain("/email/aperture/",
                "preferenze-email");
        Matcher altra = IMMAGINE.matcher(html(unica(operatore)));
        assertThat(altra.find()).isTrue();
        assertThat(altra.group(1)).as("stessa immagine per l'operatore").isEqualTo(codice);

        for (int i = 0; i < 3; i++) {
            MockHttpServletResponse pixel = http.esegui(get("/email/aperture/{codice}", codice));
            assertThat(pixel.getStatus()).isEqualTo(200);
            assertThat(pixel.getContentType()).isEqualTo(MediaType.IMAGE_GIF_VALUE);
            assertThat(pixel.getHeader("Cache-Control")).isEqualTo("no-store");
            assertThat(new String(pixel.getContentAsByteArray(), StandardCharsets.ISO_8859_1)).startsWith("GIF89a");
        }
        assertThat(conteggi(codice)).as("invii con immagine e caricamenti, anche ripetuti")
                .containsExactly(RegoleAperture.SOGLIA_EMAIL, 3);

        Map<String, Object> mese = gruppo(json(api(banco, get(RIEPILOGO)), 200), meseCorrente, "COMUNICAZIONE");
        assertThat(mese).containsEntry("stato", "DISPONIBILE").doesNotContainKey("definitivoDal");
        assertThat((Integer) mese.get("invii")).isGreaterThanOrEqualTo(RegoleAperture.SOGLIA_EMAIL);
        assertThat((Integer) mese.get("aperture")).isGreaterThanOrEqualTo(3);
    }

    @Test
    @DisplayName("Un invio con meno di 10 destinatari misurabili parte senza immagine e non conta nulla")
    void invioSottoSoglia() throws Exception {
        Account banco = scenario.banco();
        Account opt = scenario.optRichiedente();
        Account operatore = scenario.operatore(TipoErogatore.INTERNO_BANCO);

        UUID id = invia(banco, List.of(opt, operatore));
        attendiInviati(banco, id, 2);

        for (Account destinatario : List.of(opt, operatore)) {
            assertThat(String.join("\n", unica(destinatario).testi())).doesNotContain("/email/aperture/",
                    "preferenze-email");
        }
        assertThat(jdbc.queryForMap("""
                select codice, invii from comunicazioni_aperture_campagne
                 where campagna_id = (select distinct campagna_id from comunicazioni_avvisi_email
                                       where comunicazione_id = ?)
                """, id)).as("campagna senza codice e senza invii contati").containsEntry("codice", null)
                .containsEntry("invii", 0);
    }

    @Test
    @DisplayName("Con l'interruttore spento le email partono senza immagine")
    void interruttoreSpento() throws Exception {
        Account banco = scenario.banco();
        Account opt = scenario.optRichiedente();
        int versione = (Integer) json(api(banco, get(IMPOSTAZIONE)), 200).get("versioneRecord");
        json(modifica(banco, "{\"attiva\":false,\"versioneRecord\":" + versione + "}"), 200);

        UUID id = invia(banco, List.of(opt));
        attendiInviati(banco, id, 1);

        assertThat(String.join("\n", unica(opt).testi())).doesNotContain("/email/aperture/", "preferenze-email");
    }

    @Test
    @DisplayName("Un codice inventato o scaduto riceve la stessa immagine e non cambia nulla")
    void codiceSconosciuto() throws Exception {
        List<Map<String, Object>> prima = campagne();

        for (String codice : List.of(RegoleAperture.nuovoCodice(), "abc", "A".repeat(44), "codice.con.punti")) {
            MockHttpServletResponse pixel = http.esegui(get("/email/aperture/{codice}", codice));
            assertThat(pixel.getStatus()).as(codice).isEqualTo(200);
            assertThat(pixel.getContentType()).isEqualTo(MediaType.IMAGE_GIF_VALUE);
        }

        assertThat(campagne()).isEqualTo(prima);
    }

    @Test
    @DisplayName("Il riepilogo somma subito gli invii con almeno 10 email e non dà numeri agli altri gruppi")
    void riepilogoSenzaNumeriSottoSoglia() throws Exception {
        Account banco = scenario.banco();
        LocalDate sufficiente = meseCorrente.minusMonths(3);
        LocalDate insufficiente = meseCorrente.minusMonths(2);
        campagna(sufficiente, 14, 6);
        campagna(sufficiente, 5, 4);
        campagna(insufficiente, 9, 5);

        Map<String, Object> riepilogo = json(api(banco, get(RIEPILOGO)), 200);

        assertThat(riepilogo.keySet()).containsExactlyInAnyOrder("misurazioneAttiva", "gruppi");
        assertThat(gruppo(riepilogo, sufficiente, "PROMEMORIA")).containsEntry("stato", "DISPONIBILE")
                .containsEntry("invii", 14).containsEntry("aperture", 6).doesNotContainKey("definitivoDal");
        assertThat(gruppo(riepilogo, insufficiente, "PROMEMORIA")).containsEntry("stato", "DATI_INSUFFICIENTI")
                .doesNotContainKeys("invii", "aperture");
        assertThat(JsonPath.<List<Object>>read(riepilogo, "$.gruppi[*].invii")).doesNotContain(19, 9);
    }

    @Test
    @DisplayName("Impostazione e riepilogo sono del Banco: OPT e operatori ricevono 403, senza sessione 401")
    void soloIlBanco() throws Exception {
        Account opt = scenario.optRichiedente();
        Account operatore = scenario.operatore(TipoErogatore.INTERNO_BANCO);

        for (Account account : List.of(opt, operatore)) {
            assertThat(api(account, get(IMPOSTAZIONE)).getStatus()).isEqualTo(403);
            assertThat(api(account, put(IMPOSTAZIONE).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"attiva\":false,\"versioneRecord\":0}")).getStatus()).isEqualTo(403);
            assertThat(api(account, get(RIEPILOGO)).getStatus()).isEqualTo(403);
        }
        assertThat(http.esegui(get(IMPOSTAZIONE).accept(MediaType.APPLICATION_JSON)).getStatus()).isEqualTo(401);
        assertThat(http.esegui(get(RIEPILOGO).accept(MediaType.APPLICATION_JSON)).getStatus()).isEqualTo(401);
        assertThat(jdbc.queryForObject("select attiva from comunicazioni_impostazioni_misurazione", Boolean.class))
                .isTrue();
    }

    @Test
    @DisplayName("L'interruttore nasce acceso, si cambia con la versione letta e rifiuta corpi non validi")
    void interruttore() throws Exception {
        Account banco = scenario.banco();
        Map<String, Object> letta = json(api(banco, get(IMPOSTAZIONE)), 200);
        assertThat(letta).containsEntry("attiva", true).containsEntry("testiDiProva", true);
        int versione = (Integer) letta.get("versioneRecord");

        assertThat(modifica(banco, "{\"attiva\":\"no\",\"versioneRecord\":" + versione + "}").getStatus())
                .isEqualTo(400);
        assertThat(modifica(banco, "{\"attiva\":false}").getStatus()).isEqualTo(400);
        assertThat(modifica(banco, "{\"attiva\":false,\"versioneRecord\":-1}").getStatus()).isEqualTo(400);
        assertThat(modifica(banco, "{\"attiva\":false,\"versioneRecord\":" + (versione + 1) + "}").getStatus())
                .as("versione superata").isEqualTo(409);

        Map<String, Object> spenta = json(modifica(banco, "{\"attiva\":false,\"versioneRecord\":" + versione + "}"),
                200);
        assertThat(spenta).containsEntry("attiva", false).containsEntry("versioneRecord", versione + 1)
                .containsKey("aggiornataIl");
        assertThat(json(api(banco, get(RIEPILOGO)), 200)).containsEntry("misurazioneAttiva", false);
    }

    // ================================================================== supporto

    private MockHttpServletResponse modifica(Account banco, String corpo) throws Exception {
        return api(banco, put(IMPOSTAZIONE).contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private UUID invia(Account banco, List<Account> gruppo) throws Exception {
        String ids = String.join(",", gruppo.stream().map(account -> "\"" + account.id() + "\"").toList());
        String corpo = "{\"titolo\":\"Ritiro di dicembre\",\"contenuto\":\"Testo della comunicazione\","
                + "\"destinatariTipo\":\"GRUPPO_OPT_E_OPERATORI\",\"gruppo\":[" + ids + "]}";
        MockHttpServletResponse risposta = api(banco, post("/api/comunicazioni")
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
        return UUID.fromString((String) json(risposta, 201).get("id"));
    }

    /** Esegue giri espliciti di consegna finché gli avvisi della comunicazione non risultano tutti inviati. */
    private void attendiInviati(Account banco, UUID id, int attesi) throws Exception {
        DatiSintetici.attendiQuiete();
        for (int giri = 0; inviati(banco, id) < attesi; giri++) {
            assertThat(giri).as("avvisi email non inviati dopo %d giri", GIRI_MASSIMI).isLessThan(GIRI_MASSIMI);
            GiriAvvisiEmail.esegui(web);
        }
    }

    private long inviati(Account banco, UUID id) throws Exception {
        MockHttpServletResponse risposta = api(banco, get("/api/comunicazioni/{id}/avvisi-email", id));
        List<Map<String, Object>> avvisi = JsonPath.read(risposta.getContentAsString(StandardCharsets.UTF_8), "$");
        return avvisi.stream().filter(avviso -> "INVIATO".equals(avviso.get("stato"))).count();
    }

    private Email unica(Account destinatario) {
        List<Email> ricevute = posta.per(destinatario.email());
        assertThat(ricevute).as("email di " + destinatario.email()).hasSize(1);
        return ricevute.getFirst();
    }

    private static String html(Email email) {
        return email.testi().stream().filter(testo -> testo.contains("<html")).findFirst().orElseThrow();
    }

    /** {@return invii e aperture della campagna che usa il codice} */
    private List<Integer> conteggi(String codice) {
        return jdbc.queryForObject("select invii, aperture from comunicazioni_aperture_campagne where codice = ?",
                (riga, n) -> List.of(riga.getInt(1), riga.getInt(2)), codice);
    }

    private List<Map<String, Object>> campagne() {
        return jdbc.queryForList("select * from comunicazioni_aperture_campagne order by campagna_id");
    }

    /** Campagna di promemoria già chiusa del mese indicato, con i soli totali. */
    private void campagna(LocalDate mese, int invii, int aperture) {
        jdbc.update("""
                insert into comunicazioni_aperture_campagne
                    (campagna_id, genere, codice, creata_il, mese, primo_passaggio_il, scade_il, invii, aperture)
                values (?, 'PROMEMORIA', null, now(), ?, now(), now(), ?, ?)
                """, UUID.randomUUID(), Date.valueOf(mese), invii, aperture);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> gruppo(Map<String, Object> riepilogo, LocalDate mese, String genere) {
        return ((List<Map<String, Object>>) riepilogo.get("gruppi")).stream()
                .filter(g -> MESE.format(mese).equals(g.get("mese")) && genere.equals(g.get("genere")))
                .findFirst().orElseThrow(() -> new AssertionError("gruppo " + mese + " " + genere + " assente: "
                        + riepilogo));
    }

    private static Map<String, Object> json(MockHttpServletResponse risposta, int stato) throws Exception {
        String corpo = risposta.getContentAsString(StandardCharsets.UTF_8);
        assertThat(risposta.getStatus()).as(() -> "stato inatteso, corpo: " + corpo).isEqualTo(stato);
        return JsonPath.read(corpo, "$");
    }

    /** Esclusione dal profilo: vale su qualunque versione dell'informativa. */
    private void escludi(Account account) throws Exception {
        Map<String, Object> consensi = json(api(account, get(CONSENSI)), 200);
        assertThat(consensi).extractingByKey("misurazione").asInstanceOf(InstanceOfAssertFactories.MAP)
                .containsEntry("attiva", true);
        String versione = JsonPath.read(consensi, "$.misurazione.versioneInVigore");
        assertThat(api(account, put(CONSENSO).contentType(MediaType.APPLICATION_JSON)
                .content("{\"consenso\":false,\"versione\":\"" + versione + "\"}")).getStatus()).isEqualTo(200);
    }

    /** Richiesta API con la sessione dell'account e, per i comandi, il suo token CSRF. */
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
}
