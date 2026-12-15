package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/*
C5 della #324 (US-262, contratto della #680): riepilogo della lettura del Banco, GET /api/comunicazioni/riepilogo-lettura.
Accessi (403 a OPT e operatori, 401 senza sessione), nessun campo che identifichi un account, emailConsegnate a zero
quando tutte le consegne falliscono e misurabile dopo un sollecito consegnato, ricerca, filtri, ordine, pagine e
parametri non validi. Ogni prova usa una parola univoca nei titoli e la passa in testo: non legge le righe altrui.
*/
@Tag("US-262")
@DisplayName("US-262 · C5 · Riepilogo della lettura delle comunicazioni per il Banco")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = ClicEmailHttp.POSTA_US262)
@Execution(ExecutionMode.SAME_THREAD)
class RiepilogoLetturaBlackBoxTest extends BlackBoxPostgresTest {

    private static final Set<String> CAMPI_RIGA = Set.of("id", "titolo", "genere", "inviataIl", "destinatariTipo",
            "destinatari", "confermate", "emailConsegnate", "emailAperte");

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private PostaDiProvaAvvisi posta;

    @Autowired
    private OrologioDiProva orologio;

    private ClicEmailHttp clic;
    private Account banco;

    @BeforeEach
    void prepara() {
        clic = new ClicEmailHttp(web, scenario, posta, orologio);
        banco = scenario.banco();
    }

    @AfterEach
    void ripristina() {
        posta.ripristinaTutti();
    }

    @Test
    @DisplayName("C5 · Solo il Banco: 403 a OPT e operatore, 401 senza sessione; righe senza campi che identificano"
            + " un account")
    void accessiECampi() throws Exception {
        Account opt = scenario.optRichiedente();
        Account operatore = scenario.operatore(TipoErogatore.INTERNO_BANCO);
        String titolo = ClicEmailHttp.titolo("C5 campi");
        List<Account> gruppo = List.of(opt, operatore);
        UUID id = clic.invia(banco, titolo, gruppo);
        clic.attendiEmail(gruppo, 1);
        String codice = clic.codice(opt, id, 1);
        clic.clic(opt, id, codice);

        assertThat(clic.api(opt, get(ClicEmailHttp.RIEPILOGO)).getStatus()).isEqualTo(403);
        assertThat(clic.api(operatore, get(ClicEmailHttp.RIEPILOGO)).getStatus()).isEqualTo(403);
        assertThat(clic.http().esegui(get(ClicEmailHttp.RIEPILOGO).accept(MediaType.APPLICATION_JSON)).getStatus())
                .isEqualTo(401);

        MockHttpServletResponse risposta = clic.api(banco, get(ClicEmailHttp.RIEPILOGO)
                .param("testo", ClicEmailHttp.parolaDi(titolo)));
        Map<String, Object> pagina = ClicEmailHttp.json(risposta, 200);
        assertThat(pagina.keySet()).containsExactlyInAnyOrder("elementi", "pagina", "dimensione", "totale",
                "perGenere", "mesi");
        List<Map<String, Object>> righe = JsonPath.read(pagina, "$.elementi");
        assertThat(righe).singleElement().satisfies(riga -> {
            assertThat(riga.keySet()).isEqualTo(CAMPI_RIGA);
            assertThat(riga).containsEntry("destinatari", 2).containsEntry("emailConsegnate", 2)
                    .containsEntry("emailAperte", 1);
        });
        String corpo = risposta.getContentAsString(StandardCharsets.UTF_8);
        for (String individuale : List.of(opt.id().toString(), opt.email(), opt.nome(), operatore.id().toString(),
                operatore.email(), operatore.nome(), codice)) {
            assertThat(corpo).as("il riepilogo non nomina «%s»", individuale).doesNotContain(individuale);
        }
    }

    @Test
    @DisplayName("C5 · Tutte le consegne fallite: emailConsegnate 0; dopo un sollecito consegnato la comunicazione"
            + " diventa misurabile")
    void consegneFalliteEPoiSollecito() throws Exception {
        List<Account> gruppo = clic.opt(2);
        gruppo.forEach(account -> posta.guastoPer(account.email()));
        String titolo = ClicEmailHttp.titolo("C5 consegne");
        UUID id = clic.invia(banco, titolo, gruppo);
        clic.giro();
        clic.esaurisciTentativi(banco, id);
        assertThat(clic.statiAvvisi(banco, id)).containsOnly("NON_RIUSCITO");
        assertThat(gruppo).allSatisfy(a -> assertThat(posta.rifiutatePer(a.email())).isPositive());
        assertThat(clic.riga(banco, titolo, id)).containsEntry("emailConsegnate", 0).containsEntry("emailAperte", 0);

        gruppo.forEach(account -> posta.ripristinaPer(account.email()));
        assertThat(clic.sollecita(banco, id)).isEqualTo(2);
        clic.attendiEmail(gruppo, 1);

        assertThat(clic.riga(banco, titolo, id)).as("sollecito consegnato con il pulsante")
                .containsEntry("emailConsegnate", 2).containsEntry("emailAperte", 0);
    }

    @Test
    @DisplayName("C5 · Ricerca, mese, destinatari, genere, ordine «meno-aperte-email» e pagina oltre l'ultima")
    void ricercaFiltriOrdinePagine() throws Exception {
        String parola = ClicEmailHttp.parolaDi(ClicEmailHttp.titolo("C5"));
        List<Account> opt = clic.opt(2);
        Account operatore = scenario.operatore(TipoErogatore.INTERNO_BANCO);
        UUID lette = clic.invia(banco, "Chiusura sportelli " + parola, "COMUNICAZIONE", "GRUPPO_OPT", opt);
        UUID ignorata = clic.invia(banco, "Nuovi moduli " + parola, "COMUNICAZIONE", "GRUPPO_OPT_E_OPERATORI",
                List.of(opt.get(0), operatore));
        UUID promemoria = clic.invia(banco, "Schede trimestrali " + parola, "PROMEMORIA", "GRUPPO_OPT",
                List.of(opt.get(1)));
        clic.attendiEmail(opt, 2);
        clic.attendiEmail(List.of(operatore), 1);
        clic.clic(opt.get(0), lette, clic.codice(opt.get(0), lette, 1));
        String mese = clic.meseCorrente();

        Map<String, Object> tutte = clic.riepilogo(banco, "testo=" + parola);
        assertThat(tutte).containsEntry("totale", 3);
        assertThat(ordine(tutte)).as("le più recenti prima").containsExactly(promemoria, ignorata, lette);
        assertThat(JsonPath.<Integer>read(tutte, "$.perGenere.comunicazioni")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(tutte, "$.perGenere.promemoria")).isEqualTo(1);
        assertThat(JsonPath.<List<String>>read(tutte, "$.mesi")).contains(mese);

        Map<String, Object> soloPromemoria = clic.riepilogo(banco, "testo=" + parola + "&genere=promemoria");
        assertThat(ordine(soloPromemoria)).containsExactly(promemoria);
        assertThat(JsonPath.<Integer>read(soloPromemoria, "$.perGenere.comunicazioni")).isEqualTo(2);
        assertThat(ordine(clic.riepilogo(banco, "testo=sportelli " + parola))).containsExactly(lette);
        assertThat(ordine(clic.riepilogo(banco, "testo=sportelli moduli " + parola))).isEmpty();
        assertThat(ordine(clic.riepilogo(banco, "testo=" + parola + "&destinatari=GRUPPO_OPT_E_OPERATORI")))
                .containsExactly(ignorata);
        assertThat(clic.riepilogo(banco, "testo=" + parola + "&mese=" + mese)).containsEntry("totale", 3);
        assertThat(clic.riepilogo(banco, "testo=" + parola + "&mese=1999-01")).containsEntry("totale", 0);

        assertThat(ordine(clic.riepilogo(banco, "testo=" + parola + "&genere=comunicazioni&ordine=meno-aperte-email")))
                .as("prima quella che nessuno ha aperto dall'email").containsExactly(ignorata, lette);

        Map<String, Object> oltre = clic.riepilogo(banco, "testo=" + parola + "&dimensione=2&pagina=5");
        assertThat(oltre).containsEntry("totale", 3);
        assertThat(ordine(oltre)).isEmpty();
        assertThat(ordine(clic.riepilogo(banco, "testo=" + parola + "&dimensione=2&pagina=1"))).hasSize(1);
    }

    @ParameterizedTest(name = "C5 · {0}={1} non valido: 400 sul campo {0}")
    @CsvSource({"mese,2026-13", "mese,dicembre", "ordine,a-caso", "genere,lettere", "destinatari,qualcuno",
            "pagina,-1", "dimensione,0"})
    void parametroNonValido(String campo, String valore) throws Exception {
        MockHttpServletResponse risposta = clic.api(banco, get(ClicEmailHttp.RIEPILOGO).param(campo, valore));
        Map<String, Object> errore = ClicEmailHttp.json(risposta, 400);
        assertThat(JsonPath.<Map<String, Object>>read(errore, "$.campi")).containsKey(campo);
    }

    private static List<UUID> ordine(Map<String, Object> pagina) {
        List<String> id = JsonPath.read(pagina, "$.elementi[*].id");
        return new ArrayList<>(id.stream().map(UUID::fromString).toList());
    }
}
