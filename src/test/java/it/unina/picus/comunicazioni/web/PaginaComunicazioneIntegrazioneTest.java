package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pagina di una comunicazione ({@code GET /comunicazioni/{id}}) e promemoria a chi non ha letto ({@code POST
 * /api/comunicazioni/{id}/sollecito}), con login reale e PostgreSQL. La comunicazione nasce dall'invio del Banco;
 * notifiche e avvisi email si leggono e si preparano direttamente nel database.
 */
@IntegrazionePostgresql
@DisplayName("Pagina della comunicazione e promemoria a chi non ha letto: integrazione su HTTP e PostgreSQL")
class PaginaComunicazioneIntegrazioneTest {

    private static final String PAGINA = "/comunicazioni/{id}";
    private static final String SOLLECITO = "/api/comunicazioni/{id}/sollecito";
    private static final String CONFERMA = "/api/comunicazioni/{id}/ricezione";
    /** La conferma che la pagina manda da sola appena aperta, con la conferma all'apertura. */
    private static final String CONFERMA_ALL_APERTURA = CONFERMA + "?origine=APERTURA";
    private static final Instant PRIMA = Instant.parse("2026-01-01T08:00:00Z");
    /** All'apertura la frase dice la data con il mese per esteso, «12 luglio 2026, 07:00». */
    private static final String DATA_PER_ESTESO = "Lettura confermata (?:il |l’)</span><time data-confermata-il>\\d{1,2} "
            + "(gennaio|febbraio|marzo|aprile|maggio|giugno|luglio|agosto|settembre|ottobre|novembre|dicembre) "
            + "\\d{4}, \\d{2}:\\d{2}</time>";
    /** Con il pulsante la frase resta nel formato breve dell'app, «12 lug 2026, 07:00». */
    private static final String DATA_BREVE = "Hai confermato la lettura (?:il |l’)</span><time data-confermata-il>\\d{1,2} "
            + "[a-z]{3} \\d{4}, \\d{2}:\\d{2}</time>";
    /** Attesa massima per gli avvisi email, che partono al commit su un thread a parte. */
    private static final Duration ENTRO = Duration.ofSeconds(10);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private PlatformTransactionManager transazioni;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();

    private UUID banco;
    private UUID optA;
    private UUID optB;
    private UUID optEstranea;
    private UUID operatore;

    @BeforeEach
    void prepara() {
        svuotaDati();
        dati = new DatiSintetici(jdbc);
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();

        banco = dati.banco("Banco di prova");
        optA = dati.opt("OPT A", "napoli");
        optB = dati.opt("OPT B", "portici");
        optEstranea = dati.opt("OPT estranea", "napoli");
        operatore = dati.operatore("Operatore A", "INTERNO_BANCO", "napoli", false);
    }

    @AfterEach
    void svuotaDati() {
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> new DatiSintetici(jdbc).svuota());
    }

    // ------------------------------------------------------------------ pagina

    @Test
    @DisplayName("Il Banco vede testo, platea e il ritorno all'elenco da cui arriva")
    void paginaDelBanco() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Primo paragrafo.\n\nSecondo paragrafo.", optA, optB);

        String html = pagina(banco, id);

        assertThat(html).contains("Comunicazione inviata", "Ritiro di dicembre", "<p>Primo paragrafo.</p>",
                "<p>Secondo paragrafo.</p>", "Gruppo di OPT · 2 organizzazioni",
                "href=\"/banco/dashboard?vista=inviate#comunicazioni\"", "data-conferme",
                "Promemoria a chi non ha letto", "data-destinatari", "data-comunicazione-id=\"" + id + "\"");
        assertThat(html).doesNotContain("Confermo la lettura");
    }

    @Test
    @DisplayName("Un promemoria riporta il Banco all'elenco dei promemoria inviati")
    void paginaDelPromemoria() throws Exception {
        UUID id = invia("PROMEMORIA", "Promemoria scheda", "Testo sintetico", optA);

        assertThat(pagina(banco, id)).contains("Promemoria inviato",
                "href=\"/banco/dashboard?vista=promemoria-inviati#comunicazioni\"",
                "Gruppo di OPT · 1 organizzazione");
    }

    @Test
    @DisplayName("Con la conferma esplicita scelta dal Banco il destinatario vede il pulsante; dopo la conferma,"
            + " la data")
    void paginaDelDestinatario() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA, optB);
        come(banco).put("/api/comunicazioni/lettura", "{\"confermaAllApertura\": false, \"versioneRecord\": 0}")
                .andExpect(status().isOk());

        String daConfermare = pagina(optA, id);
        assertThat(daConfermare).contains("Comunicazione dal Banco", "Ritiro di dicembre", "Confermo la lettura",
                "A te e a un altro destinatario", "data-all-apertura=\"false\"", "Non ancora",
                "href=\"/opt/dashboard#comunicazioni\"");
        assertThat(daConfermare).doesNotContain("data-conferme", "data-destinatari", "organizzazioni",
                "Aprendo la comunicazione");

        come(optA).post(CONFERMA, null, id).andExpect(status().isOk());

        assertThat(pagina(optA, id)).contains("Hai confermato la lettura il").doesNotContain("Confermo la lettura")
                .containsPattern(DATA_BREVE);
    }

    @Test
    @DisplayName("Per impostazione la lettura si conferma all'apertura: niente pulsante e la data si dice «Lettura"
            + " confermata»")
    void confermaAllApertura() throws Exception {
        UUID id = invia("PROMEMORIA", "Promemoria scheda", "Testo sintetico", optA);

        String daConfermare = pagina(optA, id);
        assertThat(daConfermare).contains("Promemoria dal Banco", "Solo a te", "data-all-apertura=\"true\"",
                "Aprendo il promemoria confermi di averlo letto.",
                "Il Banco ha scelto la conferma all’apertura e ne vede la data.");
        assertThat(daConfermare).doesNotContain("Confermo la lettura", "Il Banco ti chiede di confermare");

        // La conferma la manda la pagina appena aperta, e dice che arriva dall'apertura.
        come(optA).post(CONFERMA_ALL_APERTURA, null, id).andExpect(status().isOk())
                .andExpect(jsonPath("$.confermataAllApertura").value(true));

        assertThat(pagina(optA, id)).contains("Lettura confermata il").doesNotContain("Hai confermato la lettura")
                .containsPattern(DATA_PER_ESTESO);
    }

    @Test
    @DisplayName("Una lettura già confermata dice come è arrivata la conferma, anche se poi il Banco cambia scelta")
    void confermaGiaDataNonCambiaConLaScelta() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA, optB);
        sceltaDelBanco(true, 0);
        come(optA).post(CONFERMA_ALL_APERTURA, null, id).andExpect(status().isOk());
        sceltaDelBanco(false, 1);
        come(optB).post(CONFERMA, null, id).andExpect(status().isOk());

        // Adesso serve il pulsante, ma optA ha confermato all'apertura: la sua pagina lo dice ancora.
        assertThat(pagina(optA, id)).contains("Lettura confermata il", "Il Banco vede la data della conferma.")
                .doesNotContain("Hai confermato la lettura").containsPattern(DATA_PER_ESTESO);

        sceltaDelBanco(true, 2);
        // E optB, che ha usato il pulsante, resta «Hai confermato» anche con la conferma all'apertura.
        assertThat(pagina(optB, id)).contains("Hai confermato la lettura il", "Il Banco vede la data della conferma.")
                .containsPattern(DATA_BREVE);
    }

    @Test
    @DisplayName("Pagina aperta con la conferma all'apertura, poi il Banco sceglie il pulsante: la conferma della"
            + " pagina non vale, il riscontro resta da dare e la pagina ricaricata chiede il pulsante")
    void aperturaDopoLaSceltaDelPulsante() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA);
        assertThat(pagina(optA, id)).contains("data-all-apertura=\"true\"");
        sceltaDelBanco(false, 0);

        come(optA).post(CONFERMA_ALL_APERTURA, null, id).andExpect(status().isConflict())
                .andExpect(jsonPath("$.codice").value("CONFERMA_CON_PULSANTE"));
        assertThat(riscontro(id, optA)).isEqualTo(new Riscontro(null, false));
        assertThat(notifiche(id).get(optA).lettaIl()).isNull();

        assertThat(pagina(optA, id)).contains("data-all-apertura=\"false\"", "Confermo la lettura");
        come(optA).post(CONFERMA, null, id).andExpect(status().isOk())
                .andExpect(jsonPath("$.confermataAllApertura").value(false));
        assertThat(pagina(optA, id)).contains("Hai confermato la lettura il").containsPattern(DATA_BREVE);
    }

    @Test
    @DisplayName("Pagina aperta con il pulsante, poi il Banco sceglie l'apertura: il pulsante premuto resta una"
            + " conferma con il pulsante")
    void pulsanteDopoLaSceltaDellApertura() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA);
        sceltaDelBanco(false, 0);
        assertThat(pagina(optA, id)).contains("Confermo la lettura");
        sceltaDelBanco(true, 1);

        come(optA).post(CONFERMA, null, id).andExpect(status().isOk())
                .andExpect(jsonPath("$.confermataAllApertura").value(false));

        assertThat(riscontro(id, optA).allApertura()).isFalse();
        assertThat(pagina(optA, id)).contains("Hai confermato la lettura il").doesNotContain("Lettura confermata il")
                .containsPattern(DATA_BREVE);
    }

    @Test
    @DisplayName("I ritenti, da qualsiasi origine e con qualsiasi scelta del Banco, restituiscono il primo riscontro e"
            + " non lo cambiano")
    void ritentiNonCambianoIlPrimoRiscontro() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA, optB);
        come(optA).post(CONFERMA_ALL_APERTURA, null, id).andExpect(status().isOk());
        sceltaDelBanco(false, 0);
        come(optB).post(CONFERMA, null, id).andExpect(status().isOk());
        Riscontro primoA = riscontro(id, optA);
        Riscontro primoB = riscontro(id, optB);

        for (boolean allApertura : new boolean[] {true, false}) {
            sceltaDelBanco(allApertura, allApertura ? 1 : 2);
            for (String conferma : List.of(CONFERMA, CONFERMA_ALL_APERTURA)) {
                for (UUID destinatario : List.of(optA, optB)) {
                    Riscontro primo = destinatario.equals(optA) ? primoA : primoB;
                    come(destinatario).post(conferma, null, id).andExpect(status().isOk())
                            .andExpect(jsonPath("$.confermataAllApertura").value(primo.allApertura()))
                            .andExpect(result -> assertThat(Instant.parse(
                                    JsonPath.read(result.getResponse().getContentAsString(), "$.confermataIl")))
                                    .isEqualTo(primo.confermataIl()));
                }
            }
        }
        assertThat(riscontro(id, optA)).isEqualTo(primoA).extracting(Riscontro::allApertura).isEqualTo(true);
        assertThat(riscontro(id, optB)).isEqualTo(primoB).extracting(Riscontro::allApertura).isEqualTo(false);
    }

    private void sceltaDelBanco(boolean allApertura, long versione) throws Exception {
        come(banco).put("/api/comunicazioni/lettura",
                        "{\"confermaAllApertura\": " + allApertura + ", \"versioneRecord\": " + versione + "}")
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("La pagina arriva con il tema e l'aspetto scelti dall'account su <html>")
    void paginaConTemaEAspetto() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA);
        come(optA).put("/api/account/tema", "{\"tema\": \"BANCO_ALIMENTARE\", \"aspetto\": \"SCURO\"}")
                .andExpect(status().isOk());

        assertThat(pagina(optA, id)).contains("data-tema=\"BANCO_ALIMENTARE\"", "data-aspetto=\"SCURO\"");
    }

    @Test
    @DisplayName("Chi non è fra i destinatari riceve il diniego, anche per una comunicazione inesistente")
    void estranei() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA);

        come(optEstranea).get(PAGINA, id).andExpect(status().isForbidden());
        come(operatore).get(PAGINA, id).andExpect(status().isForbidden());
        come(optEstranea).get(PAGINA, UUID.randomUUID()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Comunicazione inesistente: pagina 404 per il Banco; chi non ha fatto l'accesso va al login")
    void inesistenteEAnonimo() throws Exception {
        come(banco).get(PAGINA, UUID.randomUUID()).andExpect(status().isNotFound());
        mvc.perform(get(PAGINA, UUID.randomUUID())).andExpect(status().is3xxRedirection());
    }

    // ------------------------------------------------------------------ testo formattato

    @Test
    @Tag("task-584")
    @DisplayName("Aprire una nuova anteprima lascia intatto l'elenco degli invii del Banco")
    void anteprimaNonInvia() throws Exception {
        UUID precedente = invia("COMUNICAZIONE", "Avviso precedente", "Orario ordinario", optA);

        come(banco).post("/api/comunicazioni/anteprima", """
                {"contenuto":"## Nuovo orario"}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.html").value("<h3>Nuovo orario</h3>\n"));

        come(banco).get("/api/comunicazioni/inviate").andExpect(status().isOk())
                .andExpect(jsonPath("$.totale").value(1))
                .andExpect(jsonPath("$.elementi[0].id").value(precedente.toString()));
    }

    @Test
    @Tag("task-584")
    @DisplayName("Banco, OPT e operatore leggono la stessa struttura dell'anteprima, esclusa la OPT estranea")
    void anteprimaEInvioMisto() throws Exception {
        String testo = """
                ## Sportello

                1. Leggere [gli orari](https://banco.example/orari)
                2. Scrivere alla [segreteria](mailto:segreteria@example.org)

                <b>Nota</b> e [riferimento](file:///bozza)
                """;
        JsonMapper json = JsonMapper.builder().build();
        String risposta = come(banco).post("/api/comunicazioni/anteprima",
                        json.writeValueAsString(Map.of("contenuto", testo)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.collegamentiNonValidi[0]").value("riferimento"))
                .andReturn().getResponse().getContentAsString();
        String anteprima = JsonPath.read(risposta, "$.html");
        assertThat(anteprima).as("titolo, elenco ordinato e collegamenti leggibili")
                .contains("<h3>Sportello</h3>", "<ol>", "<li>Leggere", "<li>Scrivere",
                        "href=\"https://banco.example/orari\"", "href=\"mailto:segreteria@example.org\"",
                        "&lt;b&gt;Nota&lt;/b&gt; e riferimento")
                .doesNotContain("<b>Nota</b>", "file://");

        String inviata = come(banco).post("/api/comunicazioni", json.writeValueAsString(Map.of(
                        "titolo", "Variazione orari", "contenuto", testo,
                        "destinatariTipo", "GRUPPO_OPT_E_OPERATORI", "gruppo", List.of(optA, operatore))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(inviata, "$.id"));

        assertThat(pagina(banco, id)).as("copia del Banco").contains(anteprima);
        assertThat(pagina(optA, id)).as("copia della OPT").contains(anteprima);
        assertThat(pagina(operatore, id)).as("copia dell'operatore").contains(anteprima);
        come(optEstranea).get(PAGINA, id).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Il testo scritto con la barra di formattazione si legge formattato, con l'HTML del Banco"
            + " neutralizzato, sia dal Banco sia da chi lo riceve")
    void testoFormattato() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "## Orari\n\n**Sabato** chiuso, vedi [il sito]"
                + "(https://banco.example/orari).\n\n- latte\n- pane\n\n<script>alert(1)</script>", optA);

        for (UUID lettore : List.of(banco, optA)) {
            String html = pagina(lettore, id);
            assertThat(html).contains("<h3>Orari</h3>", "<strong>Sabato</strong> chiuso",
                    "<ul>\n<li>latte</li>\n<li>pane</li>\n</ul>", "&lt;script&gt;alert(1)&lt;/script&gt;")
                    .containsPattern("<a (?=[^>]*href=\"https://banco\\.example/orari\")(?=[^>]*target=\"_blank\")"
                            + "(?=[^>]*rel=\"noopener noreferrer\")[^>]*>il sito</a>")
                    .doesNotContain("<script>alert(1)", "## Orari", "**Sabato**");
        }
    }

    @Test
    @DisplayName("Gli elenchi delle comunicazioni danno solo l'anteprima, senza segni di formattazione; il testo"
            + " come l'ha scritto il Banco arriva con la singola comunicazione")
    void anteprimaNegliElenchi() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "## Orari\n\n**Sabato** chiuso", optA);

        come(banco).get("/api/comunicazioni/inviate").andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[0].contenuto").doesNotExist())
                .andExpect(jsonPath("$.elementi[0].anteprima").value("Orari Sabato chiuso"));
        come(optA).get("/api/comunicazioni/ricevute").andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[0].contenuto").doesNotExist())
                .andExpect(jsonPath("$.elementi[0].anteprima").value("Orari Sabato chiuso"));
        come(optA).get("/api/comunicazioni/" + id).andExpect(status().isOk())
                .andExpect(jsonPath("$.contenuto").value("## Orari\n\n**Sabato** chiuso"));
    }

    @Test
    @DisplayName("L'anteprima del testo dà al Banco l'HTML della pagina senza salvare niente; testo mancante o troppo"
            + " lungo e campi in più si segnalano sul campo; OPT e operatori non la usano")
    void anteprimaDelTesto() throws Exception {
        String anteprima = "/api/comunicazioni/anteprima";
        come(banco).post(anteprima, "{\"contenuto\": \"**Ciao** [sito](javascript:alert(1))\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.html").value("<p><strong>Ciao</strong> sito</p>\n"))
                .andExpect(jsonPath("$.collegamentiNonValidi.length()").value(1))
                .andExpect(jsonPath("$.collegamentiNonValidi[0]").value("sito"));
        come(banco).post(anteprima, "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.contenuto").value("Scrivi il testo della comunicazione"));

        come(banco).post(anteprima, "{\"contenuto\": \"" + "a".repeat(10_001) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.contenuto").value("Il testo può avere al massimo 10000 caratteri"));
        come(banco).post(anteprima, "{\"contenuto\": \"Testo\", \"titolo\": \"Oggetto\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.contenuto").value("Sono ammessi solo i campi del modulo"));

        come(optA).post(anteprima, "{\"contenuto\": \"Testo\"}").andExpect(status().isForbidden());
        come(operatore).post(anteprima, "{\"contenuto\": \"Testo\"}").andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from comunicazioni", Integer.class)).isZero();
    }

    @Test
    @DisplayName("Un collegamento senza host o con una porta non valida resta testo nel dettaglio e l'anteprima lo"
            + " segnala; quello con host, porta, percorso e query resta un collegamento")
    void collegamentiConHostOPortaNonValidi() throws Exception {
        String testo = "[Turno](https://:443), [Porta](https://picus.test:abc/ritiro) e"
                + " [Modulo](https://picus.test:8443/moduli/ritiro?giorno=sabato)";
        String valido = "<a (?=[^>]*href=\"https://picus\\.test:8443/moduli/ritiro\\?giorno=sabato\")"
                + "(?=[^>]*target=\"_blank\")(?=[^>]*rel=\"noopener noreferrer\")[^>]*>Modulo</a>";

        String anteprima = come(banco).post("/api/comunicazioni/anteprima", "{\"contenuto\": \"" + testo + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.collegamentiNonValidi.length()").value(2))
                .andExpect(jsonPath("$.collegamentiNonValidi[0]").value("Turno"))
                .andExpect(jsonPath("$.collegamentiNonValidi[1]").value("Porta"))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(anteprima, "$.html")).startsWith("<p>Turno, Porta e <a ")
                .containsPattern(valido);

        UUID id = invia("COMUNICAZIONE", "Turni di dicembre", testo, optA);
        for (UUID lettore : List.of(banco, optA)) {
            assertThat(pagina(lettore, id)).contains("Turno, Porta e <a ").containsPattern(valido)
                    .doesNotContain("https://:443", "picus.test:abc");
        }
    }

    @Test
    @DisplayName("Una comunicazione inviata prima della barra resta testo semplice: numeri e definizioni come scritti,"
            + " nella pagina e nell'anteprima degli elenchi; la stessa inviata dalla barra è Markdown")
    @Tag("task-584")
    void testoStoricoESuccessivo() throws Exception {
        String testo = "1. Napoli\n3. Portici\n\n[Turno]: 15:00 <b>sabato</b>";
        UUID storica = invia("COMUNICAZIONE", "Turni", testo, optA);
        UUID nuova = invia("COMUNICAZIONE", "Turni", testo, optA);
        // Come le righe che c'erano prima della migrazione: il formato è quello predefinito della colonna.
        jdbc.update("update comunicazioni set formato_testo = default where id = ?", storica);

        for (UUID lettore : List.of(banco, optA)) {
            assertThat(pagina(lettore, storica))
                    .contains("<p>1. Napoli\n3. Portici</p>", "<p>[Turno]: 15:00 &lt;b&gt;sabato&lt;/b&gt;</p>")
                    .doesNotContain("<ol>", "testo-formattato");
            assertThat(pagina(lettore, nuova))
                    .contains("<ol>\n<li>Napoli</li>\n<li>Portici</li>\n</ol>",
                            "<p>[Turno]: 15:00 &lt;b&gt;sabato&lt;/b&gt;</p>", "testo-formattato");
        }
        String elenco = come(optA).get("/api/comunicazioni/ricevute").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(anteprimaDi(elenco, storica)).isEqualTo("1. Napoli 3. Portici [Turno]: 15:00 <b>sabato</b>");
        assertThat(anteprimaDi(elenco, nuova)).isEqualTo("Napoli Portici [Turno]: 15:00 <b>sabato</b>");
    }

    @ParameterizedTest(name = "L'anteprima ripulisce il testo come l'invio con gli a capo «{0}»: righe vuote iniziali"
            + " e spazi finali tolti, rientro della prima riga tenuto; la pagina mostra lo stesso HTML")
    @ValueSource(strings = {"\\n", "\\r\\n"})
    void anteprimaComeLInvio(String acapo) throws Exception {
        String separatore = acapo.replace("\\n", "\n").replace("\\r", "\r");
        String testo = String.join(separatore, "", " ", "    - latte", "    - pane", "", "  ");
        String html = JsonPath.read(come(banco).post("/api/comunicazioni/anteprima",
                        "{\"contenuto\": \"" + testo.replace("\r", "\\r").replace("\n", "\\n") + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.html");

        UUID id = invia("COMUNICAZIONE", "Spesa", testo, optA);

        assertThat(html).isEqualTo("<pre><code>- latte\n- pane\n</code></pre>\n");
        assertThat(pagina(banco, id)).contains(html);
        assertThat(jdbc.queryForObject("select testo from comunicazioni where id = ?", String.class, id))
                .isEqualTo("    - latte" + separatore + "    - pane");
    }

    @Test
    @DisplayName("Un testo che formattato non mostra niente è respinto da invio e anteprima; un collegamento senza"
            + " testo mostra l'indirizzo; un promemoria con gli stessi segni li mostra come scritti")
    void testoSenzaNienteDaLeggere() throws Exception {
        String vuoto = "{\"contenuto\": \"---\\n\\n&nbsp;\", \"genere\": \"COMUNICAZIONE\","
                + " \"destinatariTipo\": \"TUTTE_LE_OPT\"}";
        String messaggio = "Una volta formattato il testo non mostra niente da leggere: scrivi qualcosa oltre ai segni"
                + " della formattazione";
        come(banco).post("/api/comunicazioni", vuoto).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.contenuto").value(messaggio));
        come(banco).post("/api/comunicazioni/anteprima", "{\"contenuto\": \"---\\n\\n&nbsp;\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.contenuto").value(messaggio));
        assertThat(jdbc.queryForObject("select count(*) from comunicazioni", Integer.class)).isZero();

        UUID senzaTesto = invia("COMUNICAZIONE", "Ritiro", "[](https://picus.test/ritiro)", optA);
        UUID promemoria = invia("PROMEMORIA", "Scheda", "---", optA);

        assertThat(pagina(optA, senzaTesto)).containsPattern(
                "<a (?=[^>]*href=\"https://picus\\.test/ritiro\")[^>]*>https://picus\\.test/ritiro</a>");
        assertThat(pagina(optA, promemoria)).contains("<p>---</p>");
    }

    // ------------------------------------------------------------------ promemoria

    @Test
    @DisplayName("Il promemoria rimette fra le non lette la notifica di chi non ha confermato e lo dice al Banco")
    void sollecito() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA, optB);
        come(optA).post(CONFERMA, null, id).andExpect(status().isOk());
        jdbc.update("""
                update comunicazioni_avvisi_operativi set letta_il = ?, registrato_il = ? where comunicazione_id = ?
                """, OffsetDateTime.parse("2026-01-02T08:00:00Z"), OffsetDateTime.parse("2026-01-01T08:00:00Z"), id);
        Instant inizio = Instant.now();

        come(banco).post(SOLLECITO, null, id).andExpect(status().isOk()).andExpect(jsonPath("$.sollecitati").value(1));

        Map<UUID, Notifica> notifiche = notifiche(id);
        assertThat(notifiche).containsOnlyKeys(optA, optB);
        assertThat(notifiche.get(optB).lettaIl()).isNull();
        assertThat(notifiche.get(optB).registrataIl()).isAfterOrEqualTo(inizio.minusSeconds(1));
        assertThat(notifiche.get(optA).lettaIl()).isNotNull();
        assertThat(notifiche.get(optA).registrataIl()).isEqualTo(PRIMA);
        assertThat(registrati(id)).isEqualTo(1);
    }

    @Test
    @DisplayName("Una notifica già tolta si registra di nuovo, con il tipo del genere della comunicazione")
    void notificaMancante() throws Exception {
        UUID id = invia("PROMEMORIA", "Promemoria scheda", "Testo sintetico", optA);
        jdbc.update("delete from comunicazioni_avvisi_operativi where comunicazione_id = ?", id);

        come(banco).post(SOLLECITO, null, id).andExpect(status().isOk()).andExpect(jsonPath("$.sollecitati").value(1));

        assertThat(jdbc.queryForList("select tipo from comunicazioni_avvisi_operativi where comunicazione_id = ?",
                String.class, id)).containsExactly("PROMEMORIA_RICEVUTO");
    }

    @Test
    @DisplayName("Il promemoria rimette in coda l'email di avviso solo di chi non ha confermato")
    void emailDiChiNonHaLetto() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA, optB);
        come(optA).post(CONFERMA, null, id).andExpect(status().isOk());
        // Le prime consegne partono al commit dell'invio: prima di chiudere gli esiti a mano si aspetta che entrambe
        // abbiano finito e rilasciato la prenotazione. Il lavoro di consegna prende solo gli avvisi in coda.
        await().atMost(ENTRO).untilAsserted(() -> assertThat(avvisiEmail(id).values())
                .extracting(riga -> riga.get("stato")).hasSize(2).containsOnly("SIMULATO"));
        jdbc.update("""
                update comunicazioni_avvisi_email set stato = 'NON_RIUSCITO', tentativi = 3, disponibile_dal = null,
                       aggiornato_il = ? where comunicazione_id = ?
                """, OffsetDateTime.parse("2026-01-01T08:00:00Z"), id);

        come(banco).post(SOLLECITO, null, id).andExpect(status().isOk());

        // Riparte soltanto l'avviso di chi non ha letto: torna in coda come sollecito e la consegna lo rispedisce.
        await().atMost(ENTRO).untilAsserted(() -> assertThat(avvisiEmail(id).get(optB).get("stato"))
                .isEqualTo("SIMULATO"));
        Map<UUID, Map<String, Object>> email = avvisiEmail(id);
        assertThat(email.get(optB).get("motivo")).isEqualTo("SOLLECITO");
        assertThat(istante(email.get(optB).get("aggiornato_il"))).isAfter(PRIMA);
        assertThat(email.get(optA).get("stato")).isEqualTo("NON_RIUSCITO");
        assertThat(email.get(optA).get("motivo")).isEqualTo("INVIO");
        assertThat(istante(email.get(optA).get("aggiornato_il"))).isEqualTo(PRIMA);
    }

    @Test
    @DisplayName("Se hanno già confermato tutti non parte nessun promemoria")
    void tuttiHannoLetto() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA);
        come(optA).post(CONFERMA, null, id).andExpect(status().isOk());

        come(banco).post(SOLLECITO, null, id).andExpect(status().isOk()).andExpect(jsonPath("$.sollecitati").value(0));
        assertThat(registrati(id)).isEqualTo(1);
    }

    @Test
    @DisplayName("Con gli account scelti il promemoria va solo a loro: notifica ed email degli altri restano com'erano")
    void sollecitoAgliScelti() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA, optB);
        await().atMost(ENTRO).untilAsserted(() -> assertThat(avvisiEmail(id).values())
                .extracting(riga -> riga.get("stato")).hasSize(2).containsOnly("SIMULATO"));
        jdbc.update("""
                update comunicazioni_avvisi_operativi set letta_il = ?, registrato_il = ? where comunicazione_id = ?
                """, OffsetDateTime.parse("2026-01-02T08:00:00Z"), OffsetDateTime.parse("2026-01-01T08:00:00Z"), id);
        jdbc.update("""
                update comunicazioni_avvisi_email set stato = 'NON_RIUSCITO', tentativi = 3, disponibile_dal = null,
                       aggiornato_il = ? where comunicazione_id = ?
                """, OffsetDateTime.parse("2026-01-01T08:00:00Z"), id);

        come(banco).post(SOLLECITO, "{\"destinatari\": [\"" + optB + "\"]}", id)
                .andExpect(status().isOk()).andExpect(jsonPath("$.sollecitati").value(1));

        Map<UUID, Notifica> notifiche = notifiche(id);
        assertThat(notifiche.get(optB).lettaIl()).isNull();
        assertThat(notifiche.get(optA).lettaIl()).isNotNull();
        assertThat(notifiche.get(optA).registrataIl()).isEqualTo(PRIMA);
        await().atMost(ENTRO).untilAsserted(() -> assertThat(avvisiEmail(id).get(optB).get("stato"))
                .isEqualTo("SIMULATO"));
        assertThat(avvisiEmail(id).get(optB).get("motivo")).isEqualTo("SOLLECITO");
        assertThat(avvisiEmail(id).get(optA).get("stato")).isEqualTo("NON_RIUSCITO");
        assertThat(registrati(id)).isEqualTo(1);
    }

    @Test
    @DisplayName("Tra gli scelti, chi ha confermato e chi non è destinatario non riceve nulla")
    void sceltiGiaConfermatiOEstranei() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA, optB);
        come(optA).post(CONFERMA, null, id).andExpect(status().isOk());

        come(banco).post(SOLLECITO, "{\"destinatari\": [\"" + optA + "\", \"" + optEstranea + "\"]}", id)
                .andExpect(status().isOk()).andExpect(jsonPath("$.sollecitati").value(0));

        assertThat(notifiche(id)).containsOnlyKeys(optA, optB);
        come(banco).post(SOLLECITO, "{\"destinatari\": []}", id)
                .andExpect(status().isOk()).andExpect(jsonPath("$.sollecitati").value(0));
    }

    @Test
    @DisplayName("Un account non riconosciuto tra gli scelti: 400 sul campo destinatari e nessun promemoria")
    void sceltiIlleggibili() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA);

        come(banco).post(SOLLECITO, "{\"destinatari\": [\"non-un-id\"]}", id)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.destinatari").isString());
        come(banco).post(SOLLECITO, "{\"destinatari\": \"" + optA + "\"}", id)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.destinatari").isString());
        come(banco).post(SOLLECITO, "{\"altro\": []}", id).andExpect(status().isBadRequest());
        assertThat(registrati(id)).isZero();
    }

    @Test
    @DisplayName("Una comunicazione a OPT e operatori dice la platea mista e i riscontri il tipo di ognuno")
    void plateaMista() throws Exception {
        String json = """
                {"titolo": "Raccolta", "contenuto": "Testo", "destinatariTipo": "GRUPPO_OPT_E_OPERATORI",
                 "gruppo": ["%s", "%s"]}
                """.formatted(optA, operatore);
        String corpo = come(banco).post("/api/comunicazioni", json).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(corpo, "$.id"));

        assertThat(pagina(banco, id)).contains("OPT e operatori · 2 destinatari");
        come(banco).get("/api/comunicazioni/{id}/riscontri", id).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.destinatarioId == '" + optA + "')].tipo").value("OPT"))
                .andExpect(jsonPath("$[?(@.destinatarioId == '" + operatore + "')].tipo").value("OPERATORE"));
    }

    @Test
    @DisplayName("Solo il Banco sollecita; una comunicazione inesistente dà 404")
    void accessiAlSollecito() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Ritiro di dicembre", "Testo sintetico", optA);

        come(optA).post(SOLLECITO, null, id).andExpect(status().isForbidden());
        come(operatore).post(SOLLECITO, null, id).andExpect(status().isForbidden());
        come(banco).post(SOLLECITO, null, UUID.randomUUID()).andExpect(status().isNotFound());
        assertThat(registrati(id)).isZero();
    }

    // ------------------------------------------------------------------ supporto

    /** Notifica di un destinatario: quando è stata registrata e se è stata letta. */
    private record Notifica(Instant registrataIl, Instant lettaIl) {}

    private record Riscontro(Instant confermataIl, boolean allApertura) {}

    /** Riscontro salvato del destinatario: istante della prima conferma, se c'è, e se è arrivata all'apertura. */
    private Riscontro riscontro(UUID comunicazione, UUID destinatario) {
        return jdbc.queryForObject("""
                select confermata_il, confermata_all_apertura from comunicazioni_destinatari
                where comunicazione_id = ? and destinatario_id = ?
                """, (rs, riga) -> {
            OffsetDateTime confermata = rs.getObject("confermata_il", OffsetDateTime.class);
            return new Riscontro(confermata == null ? null : confermata.toInstant(),
                    rs.getBoolean("confermata_all_apertura"));
        }, comunicazione, destinatario);
    }

    private UUID invia(String genere, String titolo, String contenuto, UUID... gruppo) throws Exception {
        String elenco = List.of(gruppo).stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(", "));
        String json = """
                {"titolo": "%s", "contenuto": "%s", "genere": "%s", "destinatariTipo": "GRUPPO_OPT", "gruppo": [%s]}
                """.formatted(titolo, contenuto.replace("\r", "\\r").replace("\n", "\\n"), genere, elenco);
        String corpo = come(banco).post("/api/comunicazioni", json)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(corpo, "$.id"));
    }

    /** {@return l'anteprima della comunicazione indicata in un elenco JSON di comunicazioni} */
    private static String anteprimaDi(String elenco, UUID comunicazione) {
        List<String> anteprime = JsonPath.read(elenco, "$.elementi[?(@.id == '" + comunicazione + "')].anteprima");
        assertThat(anteprime).hasSize(1);
        return anteprime.get(0);
    }

    private String pagina(UUID account, UUID comunicazione) throws Exception {
        return come(account).get(PAGINA, comunicazione).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }

    private Map<UUID, Notifica> notifiche(UUID comunicazione) {
        Map<UUID, Notifica> esito = new HashMap<>();
        jdbc.query("""
                select destinatario_id, registrato_il, letta_il from comunicazioni_avvisi_operativi
                where comunicazione_id = ?
                """, rs -> {
            OffsetDateTime letta = rs.getObject("letta_il", OffsetDateTime.class);
            esito.put(rs.getObject("destinatario_id", UUID.class), new Notifica(
                    rs.getObject("registrato_il", OffsetDateTime.class).toInstant(),
                    letta == null ? null : letta.toInstant()));
        }, comunicazione);
        return esito;
    }

    private Map<UUID, Map<String, Object>> avvisiEmail(UUID comunicazione) {
        return jdbc.queryForList("""
                select destinatario_id, stato, motivo, aggiornato_il from comunicazioni_avvisi_email
                where comunicazione_id = ?
                """, comunicazione).stream()
                .collect(Collectors.toMap(riga -> (UUID) riga.get("destinatario_id"), riga -> riga));
    }

    private static Instant istante(Object valore) {
        return valore instanceof OffsetDateTime data ? data.toInstant() : ((java.sql.Timestamp) valore).toInstant();
    }

    /** Promemoria riusciti registrati nel registro delle operazioni per la comunicazione. */
    private int registrati(UUID comunicazione) {
        return jdbc.queryForObject("""
                select count(*) from registro_operazioni
                where operazione = 'COMUNICAZIONE_SOLLECITO' and risorsa = ? and esito = 'RIUSCITA'
                """, Integer.class, comunicazione.toString());
    }
}
