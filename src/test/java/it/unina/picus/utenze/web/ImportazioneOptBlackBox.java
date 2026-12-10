package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.Capacita;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.ClientHttp.Csrf;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.InvioEmail;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.PostgresqlDiProva;
import it.unina.picus.shared.ScenarioAccessi;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.AccountAmministrativo;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.ElencoAccountBanco;
import it.unina.picus.utenze.interno.applicazione.ElencoAccountBanco.RicercaAccount;

import jakarta.servlet.Filter;

/**
 * Base dei test black box della User Story #24 "Importazione delle OPT da CSV" (task #151).
 *
 * <p>{@code CA-nn} è l'n-esimo criterio di accettazione della #24. La capacità
 * {@link Capacita#IMPORTAZIONE_OPT} è consegnata con la #202: se la rotta manca, i casi falliscono prima di
 * preparare i dati.</p>
 *
 * <p>Le importazioni passano solo dalla rotta HTTP. Il database riceve direttamente i soli dati preparatori e
 * si legge soltanto per ciò che nessuna API espone: conteggi, hash della password e inviti ancora
 * in coda ({@code utenze_inviti_importazione_opt}, la cui riga è rimossa a consegna riuscita).</p>
 *
 * <p>Non si estende {@code AccessiBlackBoxTest}: il suo tag US-28 è ereditato e il suo database è condiviso con
 * altri contesti, i cui job potrebbero consegnare gli inviti al posto del doppio di {@link InvioEmail}. Il
 * database di {@link PostgresqlDiProva} appartiene invece a questo solo contesto. I dati non si ripuliscono:
 * ogni test usa valori nuovi e confronta sempre prima e dopo.</p>
 */
@SpringBootTest
@Import(PostgresqlDiProva.class)
@Tag("blackbox")
@Tag("US-24")
abstract class ImportazioneOptBlackBox {

    static final String IMPORTAZIONI = "/api/opt/importazioni";
    static final String INTESTAZIONE = "codice_struttura,nome_opt,comune,email";
    static final String COMUNE = "napoli";
    static final String ALTRO_COMUNE = "pozzuoli";

    /** Tempo massimo per la consegna asincrona di un invito. */
    private static final Duration ATTESA_INVIO = Duration.ofSeconds(8);

    /** Riga del CSV; i metodi {@code con…} ne cambiano un solo campo. */
    record Riga(String codice, String nome, String comune, String email) {

        Riga conCodice(String valore) {
            return new Riga(valore, nome, comune, email);
        }

        Riga conNome(String valore) {
            return new Riga(codice, valore, comune, email);
        }

        Riga conComune(String valore) {
            return new Riga(codice, nome, valore, email);
        }

        Riga conEmail(String valore) {
            return new Riga(codice, nome, comune, valore);
        }

        String csv() {
            return String.join(",", codice, nome, comune, email);
        }
    }

    /** Esito di una riga del report. */
    record EsitoRiga(String esito, List<String> motivi) {}

    /** Dati di un account riletti dopo un'operazione. */
    record Utenza(AccountAmministrativo dati, String hashPassword) {}

    /** Stato completo delle utenze, per il confronto prima/dopo. */
    record Istantanea(Map<UUID, Utenza> utenze, long account, long profiliOpt) {}

    @Autowired
    private WebApplicationContext web;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    AmministrazioneUtenze utenze;
    @Autowired
    ElencoAccountBanco elenco;
    @Autowired
    AutenticazioneUtenze autenticazione;
    @MockitoBean
    InvioEmail posta;

    /** Esegue i soli caricamenti: il builder multipart non è del tipo accettato da {@link ClientHttp#esegui}. */
    private MockMvc mvc;

    ClientHttp http;
    ScenarioAccessi scenario;

    /** Il controllo su capacità e rotta precede qualunque dato preparatorio. */
    @BeforeEach
    void preparaImportazione() throws Exception {
        http = new ClientHttp(web);
        mvc = MockMvcBuilders.webAppContextSetup(web)
                .addFilters(web.getBean("springSecurityFilterChain", Filter.class)).build();
        http.richiediEndpointDellaCapacita(Capacita.IMPORTAZIONE_OPT,
                post(IMPORTAZIONI).contentType(MediaType.MULTIPART_FORM_DATA).accept(MediaType.APPLICATION_JSON));
        scenario = new ScenarioAccessi(web);
    }

    // ------------------------------------------------------------------ dati sintetici

    /** Riga valida di una OPT mai vista. */
    static Riga nuovaRiga() {
        String unico = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return new Riga("T24-" + unico.toUpperCase(Locale.ROOT), "OPT sintetica " + unico, COMUNE,
                "opt-" + unico + "@picus.test");
    }

    /** OPT già registrata e attiva, con password di prova. */
    Account optRegistrata() {
        Account opt = scenario.opt(COMUNE);
        // stesso formato maiuscolo con cui il Banco registra il codice struttura
        jdbc.update("update utenze_profili_opt set codice_struttura = upper(codice_struttura) where account_id = ?",
                opt.id());
        return opt;
    }

    void impostaStato(Account account, UtenzeApi.StatoUtenza stato) {
        jdbc.update("update utenze_account set stato = ? where id = ?", stato.name(), account.id());
    }

    /** Riga CSV con gli stessi dati della OPT già registrata. */
    Riga rigaDi(Account opt) {
        Utenza u = istantanea().utenze().get(opt.id());
        return new Riga(u.dati().riferimento(), u.dati().nomeVisualizzato(), u.dati().comuneCodice(),
                u.dati().email());
    }

    static String csv(Riga... righe) {
        StringBuilder testo = new StringBuilder(INTESTAZIONE).append('\n');
        for (Riga riga : righe) {
            testo.append(riga.csv()).append('\n');
        }
        return testo.toString();
    }

    // ------------------------------------------------------------------ importazione

    /** Caricamento multipart del file nella sessione indicata. */
    static RequestBuilder caricamento(MockHttpSession sessione, Csrf csrf, byte[] contenuto) {
        return caricamento(IMPORTAZIONI, sessione, csrf, contenuto);
    }

    /** Caricamento multipart del file sulla rotta indicata: l'importazione o il suo controllo preliminare. */
    static RequestBuilder caricamento(String rotta, MockHttpSession sessione, Csrf csrf, byte[] contenuto) {
        return multipart(rotta).file(new MockMultipartFile("file", "opt.csv", "text/csv", contenuto))
                .session(sessione).header(csrf.header(), csrf.token()).accept(MediaType.APPLICATION_JSON);
    }

    /** Esegue un caricamento con la catena di Spring Security attiva. */
    MockHttpServletResponse esegui(RequestBuilder caricamento) throws Exception {
        return mvc.perform(caricamento).andReturn().getResponse();
    }

    MockHttpServletResponse carica(Account attore, byte[] contenuto) throws Exception {
        MockHttpSession sessione = http.accedi(attore);
        return esegui(caricamento(sessione, http.csrf(sessione), contenuto));
    }

    /** Importazione riuscita del Banco: report per numero di riga (l'intestazione è la 1). */
    Map<Integer, EsitoRiga> importa(String csv) throws Exception {
        MockHttpServletResponse risposta = carica(scenario.banco(), csv.getBytes(StandardCharsets.UTF_8));
        assertEquals(200, risposta.getStatus(), "un CSV leggibile deve produrre il report");
        return report(risposta);
    }

    /** Esiti della risposta per numero di riga, sia dell'importazione sia del controllo preliminare. */
    static Map<Integer, EsitoRiga> report(MockHttpServletResponse risposta) throws Exception {
        List<Map<String, Object>> righe = JsonPath.read(risposta.getContentAsString(StandardCharsets.UTF_8), "$.righe");
        Map<Integer, EsitoRiga> report = new LinkedHashMap<>();
        for (Map<String, Object> riga : righe) {
            @SuppressWarnings("unchecked")
            List<String> motivi = (List<String>) riga.get("motivi");
            EsitoRiga doppia = report.put(((Number) riga.get("numeroRiga")).intValue(),
                    new EsitoRiga((String) riga.get("esito"), motivi));
            assertNull(doppia, "numero di riga ripetuto nel report");
        }
        return report;
    }

    static void assertEsito(String atteso, Map<Integer, EsitoRiga> report, int numero) {
        EsitoRiga riga = report.get(numero);
        assertNotNull(riga, () -> "riga " + numero + " assente dal report " + report);
        assertEquals(atteso, riga.esito(), () -> "esito della riga " + numero + ": " + riga);
    }

    static void assertScartata(Map<Integer, EsitoRiga> report, int numero) {
        assertEsito("SCARTATA", report, numero);
        assertSegnalata(report, numero);
    }

    /** La riga è nel report con almeno un motivo, senza fissarne il testo. */
    static void assertSegnalata(Map<Integer, EsitoRiga> report, int numero) {
        EsitoRiga riga = report.get(numero);
        assertNotNull(riga, () -> "riga " + numero + " assente dal report " + report);
        assertNotNull(riga.motivi(), () -> "riga " + numero + " senza motivi");
        assertFalse(riga.motivi().isEmpty(), () -> "riga " + numero + " senza motivi");
        assertTrue(riga.motivi().stream().noneMatch(String::isBlank), () -> "motivo vuoto alla riga " + numero);
    }

    // ------------------------------------------------------------------ riletture

    Istantanea istantanea() {
        Map<UUID, Utenza> tutte = new HashMap<>();
        for (RuoloUtente ruolo : List.of(RuoloUtente.OPT, RuoloUtente.OPERATORE)) {
            for (AccountAmministrativo dati : account(ruolo)) {
                String hash = jdbc.queryForObject("select password_hash from utenze_account where id = ?",
                        String.class, dati.id());
                tutte.put(dati.id(), new Utenza(dati, hash));
            }
        }
        return new Istantanea(tutte, conta("utenze_account"), conta("utenze_profili_opt"));
    }

    /** Tutti gli account del ruolo come li elenca il Banco, una pagina dopo l'altra. */
    private List<AccountAmministrativo> account(RuoloUtente ruolo) {
        IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
        List<AccountAmministrativo> letti = new ArrayList<>();
        for (int numero = 0; ; numero++) {
            var pagina = elenco.cerca(banco, new RicercaAccount("", ruolo, null,
                    new Paginazione(numero, Paginazione.DIMENSIONE_MASSIMA)));
            letti.addAll(pagina.elementi());
            if (letti.size() >= pagina.totale() || pagina.elementi().isEmpty()) {
                return letti;
            }
        }
    }

    private long conta(String tabella) {
        return jdbc.queryForObject("select count(*) from " + tabella, Long.class);
    }

    /** Account OPT con il codice struttura indicato: al più uno. */
    AccountAmministrativo optConCodice(String codice) {
        List<AccountAmministrativo> trovate = account(RuoloUtente.OPT).stream()
                .filter(a -> codice.equalsIgnoreCase(a.riferimento())).toList();
        assertTrue(trovate.size() <= 1, () -> "più account per la stessa OPT: " + trovate);
        return trovate.isEmpty() ? null : trovate.getFirst();
    }

    /** Verifica che, rispetto a prima, siano nate soltanto le OPT indicate e nulla sia cambiato nelle altre. */
    void assertSoloNuove(Istantanea prima, Riga... attese) {
        Istantanea dopo = istantanea();
        assertEquals(prima.account() + attese.length, dopo.account(), "numero di account");
        assertEquals(prima.profiliOpt() + attese.length, dopo.profiliOpt(), "numero di profili OPT");
        prima.utenze().forEach((id, utenza) ->
                assertEquals(utenza, dopo.utenze().get(id), "utenza esistente alterata"));
        for (Riga attesa : attese) {
            assertNotNull(optConCodice(attesa.codice()), () -> "OPT non importata: " + attesa);
        }
    }

    // ------------------------------------------------------------------ email

    /** Token dei link di attivazione inviati all'indirizzo, in ordine di invio. */
    List<String> tokenInviati(String email) {
        return Mockito.mockingDetails(posta).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals("inviaLinkAttivazione"))
                .filter(i -> email.equalsIgnoreCase(i.getArgument(0)))
                .map(i -> i.<String>getArgument(2)).toList();
    }

    /** Attende l'invito di ogni nuova OPT e verifica che ne parta uno solo. */
    void attendiUnInvito(Riga... nuove) throws InterruptedException {
        long scadenza = System.nanoTime() + ATTESA_INVIO.toNanos();
        for (Riga nuova : nuove) {
            while (tokenInviati(nuova.email()).isEmpty() && System.nanoTime() < scadenza) {
                Thread.sleep(100);
            }
            assertEquals(1, tokenInviati(nuova.email()).size(), () -> "inviti inviati a " + nuova.email());
        }
    }

    /**
     * Attende che la consegna degli inviti di queste OPT sia conclusa: l'email parte prima che la riga esca dalla
     * coda, quindi l'invio osservato non basta.
     */
    void attendiCodaConclusa(Riga... importate) throws InterruptedException {
        List<String> destinatari = Stream.of(importate).map(Riga::email).toList();
        long scadenza = System.nanoTime() + ATTESA_INVIO.toNanos();
        while (!invitiPendenti(destinatari).isEmpty() && System.nanoTime() < scadenza) {
            Thread.sleep(100);
        }
        assertNessunInvitoPendente(destinatari);
    }

    /** Email, tra quelle indicate, il cui account ha un invito in coda; la coda di altri account è ignorata. */
    private List<String> invitiPendenti(List<String> destinatari) {
        return destinatari.stream().filter(email -> jdbc.queryForObject("""
                select count(*) from utenze_inviti_importazione_opt i
                  join utenze_account a on a.id = i.account_id where lower(a.email) = lower(?)
                """, Long.class, email) > 0).toList();
    }

    private void assertNessunInvitoPendente(List<String> destinatari) {
        assertThat(invitiPendenti(destinatari)).as("nessun invito atteso in coda").isEmpty();
    }

    /** Conteggio degli invii per destinatario. */
    Map<String, Integer> invii(List<String> destinatari) {
        Map<String, Integer> conteggio = new HashMap<>();
        destinatari.forEach(email -> conteggio.put(email, tokenInviati(email).size()));
        return conteggio;
    }

    /**
     * Verifica che nessun nuovo invito sia in coda per i destinatari né li raggiunga.
     *
     * <p>Un invito entra in coda nella stessa transazione dell'azione e ne esce solo dopo l'invio, mentre il giro
     * che lo consegna è svegliato al commit, prima della risposta. Quindi, finiti i giri in corso, una coda vuota per
     * i destinatari e un conteggio invariato bastano: nessun invio per loro può partire dopo. Senza finestre di
     * tempo, anche l'ultimo tentativo automatico, che toglie la riga prima dell'invio, è già concluso.</p>
     */
    void assertInviiInvariati(Map<String, Integer> prima) {
        List<String> destinatari = List.copyOf(prima.keySet());
        assertNessunInvitoPendente(destinatari);
        DatiSintetici.attendiQuiete();
        assertNessunInvitoPendente(destinatari);
        assertThat(invii(destinatari)).as("nessun nuovo invio email atteso").isEqualTo(prima);
    }
}
