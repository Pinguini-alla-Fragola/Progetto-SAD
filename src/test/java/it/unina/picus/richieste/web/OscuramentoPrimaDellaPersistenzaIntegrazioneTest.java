package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.richieste.web.RizzoPiiDiProva.Comportamento;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Collaudo della #315 per la User Story #257: la descrizione di una richiesta viene oscurata prima di essere salvata.
 *
 * <p>Invio via HTTP, PostgreSQL 17 in Docker e servizio RizzoPII simulato sulla rete locale ({@link RizzoPiiDiProva},
 * lo stesso di {@link InvioConOscuramentoPostgresTest}, con cui condivide il contesto), così ogni risposta del
 * modello (anche quelle in errore o in ritardo) è sotto controllo del test. Tutti i dati sono sintetici. Oltre alla
 * tabella delle richieste, i controlli di mancata persistenza scorrono ogni colonna di testo dello schema: il testo
 * originale non deve finire in nessuna tabella, né nelle risposte HTTP, né nei log.</p>
 */
@IntegrazionePostgresql
@Import(RizzoPiiDiProva.Configurazione.class)
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Oscuramento della descrizione prima della persistenza (#315, US #257)")
class OscuramentoPrimaDellaPersistenzaIntegrazioneTest {

    private static final String MESSAGGIO_RIPROVA =
            "Non riusciamo a inviare la richiesta in questo momento: riprova tra qualche minuto";

    /** Esempio dei criteri di accettazione della #257. */
    private static final Descrizione ESEMPIO_STORIA = descrizione(
            "La misura serve a ", new Dato("FULLNAME", "[FULLNAME_1]", "Mario Rossi"), " per il trasporto");
    private static final String ESEMPIO_STORIA_OSCURATO = "La misura serve a [Persona 1] per il trasporto";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private UUID titolare;
    private UUID altraOpt;
    private UUID banco;

    @BeforeEach
    void prepara() {
        RizzoPiiDiProva.azzera(ESEMPIO_STORIA.risposta());
        jdbc.update("""
                update richieste_impostazioni_privacy
                set oscuramento_attivo = true, versione_record = 0, aggiornata_il = null, aggiornata_da = null
                """);
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        titolare = dati.opt("OPT titolare", "napoli");
        altraOpt = dati.opt("OPT estranea", "napoli");
        banco = dati.banco("Banco");
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Segnaposto e testo leggibile
    // ---------------------------------------------------------------------------------------------------------------

    @Test
    @DisplayName("Esempio della storia: database, dettaglio API e pagina di Banco e OPT titolare hanno il segnaposto")
    void esempioDellaStoria(CapturedOutput log) throws Exception {
        UUID id = inviaConSuccesso(ESEMPIO_STORIA.testo());

        assertThat(descrizioneSalvata(id)).isEqualTo(ESEMPIO_STORIA_OSCURATO);
        for (var lettore : List.of(lettore(titolare, "OPT"), lettore(banco, "BANCO"))) {
            mvc.perform(get("/api/richieste/{id}", id).with(lettore))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.description").value(ESEMPIO_STORIA_OSCURATO));
            assertThat(pagina(id, lettore)).contains(ESEMPIO_STORIA_OSCURATO).doesNotContain("Mario Rossi");
        }
        assertThat(RizzoPiiDiProva.ricevuti()).hasSize(1);
        assertThat(RizzoPiiDiProva.ricevuti().getFirst()).contains("\"text\":\"" + ESEMPIO_STORIA.testo() + "\"")
                .contains("\"include_mapping\":false");
        assertNessunaTraccia(log, "Mario Rossi");
    }

    @Test
    @DisplayName("Più entità nello stesso testo: segnaposto per categoria, stesso valore stesso numero")
    void piuEntitaNelloStessoTesto(CapturedOutput log) throws Exception {
        var descrizione = descrizione(
                "Per ", new Dato("FULLNAME", "[FULLNAME_1]", "Mario Rossi"),
                " (codice fiscale ", new Dato("CF", "[CF_1]", "RSSMRA85H12F205Y"),
                "), 82 anni, residente in ", new Dato("STREET", "[STREET_1]", "via Toledo"),
                " 15 a Napoli, serve il trasporto con la figlia ", new Dato("FULLNAME", "[FULLNAME_2]", "Anna Bianchi"),
                ". Contatti: ", new Dato("EMAIL", "[EMAIL_1]", "anna.bianchi@example.com"),
                ", utente ", new Dato("USERNAME", "[USERNAME_1]", "abianchi82"),
                ". Richiamare ", new Dato("FULLNAME", "[FULLNAME_1]", "Mario Rossi"), " dopo le 15.");
        RizzoPiiDiProva.corpo(descrizione.risposta());

        UUID id = inviaConSuccesso(descrizione.testo());

        String attesa = "Per [Persona 1] (codice fiscale [Codice fiscale 1]), 82 anni, residente in [Indirizzo 1] 15 a "
                + "Napoli, serve il trasporto con la figlia [Persona 2]. Contatti: [Email 1], utente "
                + "[Dato personale 1]. Richiamare [Persona 1] dopo le 15.";
        assertThat(descrizioneSalvata(id)).isEqualTo(attesa);
        mvc.perform(get("/api/richieste/{id}", id).with(lettore(banco, "BANCO")))
                .andExpect(jsonPath("$.description").value(attesa));
        // Età, civico, comune e orario restano: danno al Banco il contesto. È il servizio a lasciarli in chiaro.
        assertThat(RizzoPiiDiProva.ricevuti().getFirst()).contains("\"exclude_tags\"", "\"AGE\"", "\"BUILDINGNUM\"", "\"CITY\"",
                "\"TIME\"");
        assertNessunaTraccia(log, "Mario Rossi", "RSSMRA85H12F205Y", "via Toledo", "Anna Bianchi",
                "anna.bianchi@example.com", "abianchi82");
    }

    @Test
    @DisplayName("Identificativi non riconosciuti dal modello: i controlli sui formati li sostituiscono comunque")
    void formatiSostituitiAncheSeIlModelloNonLiRiconosce(CapturedOutput log) throws Exception {
        String testo = "Ricontattare al 333 1234567 oppure a famiglia.esposito@example.com; "
                + "codice fiscale SPSGNN80A01F839X.";
        RizzoPiiDiProva.corpo(descrizione(testo).risposta());

        UUID id = inviaConSuccesso(testo);

        assertThat(descrizioneSalvata(id))
                .isEqualTo("Ricontattare al [Telefono 1] oppure a [Email 1]; codice fiscale [Codice fiscale 1].");
        assertNessunaTraccia(log, "1234567", "famiglia.esposito@example.com", "SPSGNN80A01F839X");
    }

    @Test
    @DisplayName("Nessun dato personale rilevato: la descrizione si salva e si mostra invariata")
    void descrizioneSenzaDatiPersonali() throws Exception {
        String testo = "Serve il trasporto settimanale per una visita in ospedale a Napoli, in mattinata.";
        RizzoPiiDiProva.corpo(descrizione(testo).risposta());

        UUID id = inviaConSuccesso(testo);

        assertThat(RizzoPiiDiProva.ricevuti()).hasSize(1);
        assertThat(descrizioneSalvata(id)).isEqualTo(testo);
        mvc.perform(get("/api/richieste/{id}", id).with(lettore(titolare, "OPT")))
                .andExpect(jsonPath("$.description").value(testo));
    }

    @Test
    @DisplayName("Descrizione assente, nulla o di soli spazi: resta assente e il servizio non viene chiamato")
    void descrizioneAssente() throws Exception {
        List<UUID> inviate = new ArrayList<>();
        for (String campo : List.of("", ",\"description\":null", ",\"description\":\"   \"")) {
            String corpo = invia(corpoInvio(campo), UUID.randomUUID().toString())
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            inviate.add(UUID.fromString(JsonPath.read(corpo, "$.id")));
        }

        assertThat(RizzoPiiDiProva.ricevuti()).isEmpty();
        for (UUID id : inviate) {
            assertThat(descrizioneSalvata(id)).isNull();
            mvc.perform(get("/api/richieste/{id}", id).with(lettore(titolare, "OPT")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.description").doesNotExist());
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Permessi di lettura
    // ---------------------------------------------------------------------------------------------------------------

    @Test
    @DisplayName("Permessi di lettura: Banco e OPT titolare vedono il testo oscurato, anche dopo l'assegnazione")
    void permessiDiLettura() throws Exception {
        UUID id = inviaConSuccesso(ESEMPIO_STORIA.testo());
        UUID erogatore = dati.operatore("Operatore assegnato", "INTERNO_BANCO", "napoli", false, m01);
        UUID operatoreEstraneo = dati.operatore("Operatore estraneo", "INTERNO_BANCO", "napoli", false, m01);

        // Richiesta appena creata: l'operatore non è ancora l'erogatore assegnato.
        assertThat(dati.stato(id)).isEqualTo("CREATA");
        verificaLetture(id, operatoreEstraneo);
        mvc.perform(get("/api/richieste/{id}", id).with(lettore(erogatore, "OPERATORE")))
                .andExpect(status().isForbidden());

        // Assegnazione con il flusso del Banco: presa in carico, contatto, disponibilità, assegnazione.
        assegnaConIlFlussoDelBanco(id, erogatore);
        assertThat(dati.stato(id)).isEqualTo("IN_PROGRAMMAZIONE");
        assertThat(dati.erogatoreAssegnato(id)).isEqualTo(erogatore);
        assertThat(descrizioneSalvata(id)).isEqualTo(ESEMPIO_STORIA_OSCURATO);

        verificaLetture(id, operatoreEstraneo);
        // L'erogatore assegnato consulta la pratica ma non la descrizione, nemmeno oscurata.
        mvc.perform(get("/api/richieste/{id}", id).with(lettore(erogatore, "OPERATORE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.richiesta.stato").value("IN_PROGRAMMAZIONE"))
                .andExpect(jsonPath("$.erogatoreAssegnatoId").value(erogatore.toString()))
                .andExpect(jsonPath("$.description").doesNotExist());
    }

    /** Letture con i diversi ruoli, uguali in ogni stato della pratica. */
    private void verificaLetture(UUID id, UUID operatoreEstraneo) throws Exception {
        for (var lettore : List.of(lettore(titolare, "OPT"), lettore(banco, "BANCO"))) {
            mvc.perform(get("/api/richieste/{id}", id).with(lettore))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.description").value(ESEMPIO_STORIA_OSCURATO));
            assertThat(pagina(id, lettore)).contains(ESEMPIO_STORIA_OSCURATO).doesNotContain("Mario Rossi");
        }
        mvc.perform(get("/api/richieste/{id}", id).with(lettore(altraOpt, "OPT")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/richieste/{id}", id).with(lettore(operatoreEstraneo, "OPERATORE")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/richieste/{id}", id)).andExpect(status().isUnauthorized());
        // La lettura in blocco omette le pratiche che l'attore non può consultare.
        mvc.perform(get("/api/richieste").param("ids", id.toString()).with(lettore(altraOpt, "OPT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/richieste").param("ids", id.toString()).with(lettore(banco, "BANCO")))
                .andExpect(jsonPath("$[0].description").value(ESEMPIO_STORIA_OSCURATO));
    }

    private void assegnaConIlFlussoDelBanco(UUID id, UUID erogatore) throws Exception {
        mvc.perform(post("/api/richieste/{id}/presa-in-carico", id).with(lettore(banco, "BANCO")).with(csrf()))
                .andExpect(status().isOk());
        String corpo = mvc.perform(post("/api/richieste/{id}/contatti", id).with(lettore(banco, "BANCO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"erogatoreId\":\"" + erogatore + "\",\"ambito\":\"STESSO_COMUNE\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        UUID contatto = UUID.fromString(JsonPath.read(corpo, "$.id"));
        mvc.perform(post("/api/contatti-disponibilita/{id}/risposta", contatto).with(lettore(erogatore, "OPERATORE"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"disponibile\": true}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/contatti-disponibilita/{id}/assegnazione", contatto).with(lettore(banco, "BANCO"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("IN_PROGRAMMAZIONE"));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Errori e timeout
    // ---------------------------------------------------------------------------------------------------------------

    /** Guasti del servizio di oscuramento, con il motivo atteso nel log. */
    enum Guasto {
        ERRORE_HTTP("risposta HTTP 500"),
        TIMEOUT("nessuna risposta entro 1000 ms"),
        CONNESSIONE_INTERROTTA("servizio non raggiungibile"),
        RISPOSTA_NON_JSON("risposta non leggibile"),
        RISPOSTA_INCOERENTE("risposta incoerente con il testo inviato"),
        RISPOSTA_SENZA_SEGMENTI("risposta senza segmenti validi");

        private final String motivo;

        Guasto(String motivo) {
            this.motivo = motivo;
        }

        void applica() {
            switch (this) {
                case ERRORE_HTTP -> {
                    RizzoPiiDiProva.stato(500);
                    RizzoPiiDiProva.corpo("{\"error\":\"internal\"}");
                }
                case TIMEOUT -> RizzoPiiDiProva.comportamento(Comportamento.LENTO);
                case CONNESSIONE_INTERROTTA -> RizzoPiiDiProva.comportamento(Comportamento.INTERROTTO);
                case RISPOSTA_NON_JSON -> RizzoPiiDiProva.corpo("<html>errore</html>");
                case RISPOSTA_INCOERENTE -> RizzoPiiDiProva.corpo(
                        "{\"segments\":[{\"t\":\"Un altro testo \"},"
                        + "{\"label\":\"FULLNAME\",\"ph\":\"[FULLNAME_1]\"}]}");
                case RISPOSTA_SENZA_SEGMENTI -> RizzoPiiDiProva.corpo("{\"segments\":[],\"mapping\":{}}");
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Guasto.class)
    @DisplayName("Servizio guasto o lento: 503 con invito a riprovare, nessuna richiesta, nessuna traccia del testo")
    void servizioGuastoNonCreaLaRichiesta(Guasto guasto, CapturedOutput log) throws Exception {
        var descrizione = descrizione(
                "Trasporto per ", new Dato("FULLNAME", "[FULLNAME_1]", "Gennaro Esposito"),
                ", codice fiscale ", new Dato("CF", "[CF_1]", "SPSGNR70A01F839K"), ", tel. 081 7654321");
        RizzoPiiDiProva.corpo(descrizione.risposta());
        guasto.applica();
        int richiestePrima = righe();

        String risposta = invia(corpoConDescrizione(descrizione.testo()), UUID.randomUUID().toString())
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codice").value("RICHIESTA_NON_REGISTRATA"))
                .andExpect(jsonPath("$.messaggio").value(MESSAGGIO_RIPROVA))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(righe()).as("nessuna richiesta creata").isEqualTo(richiestePrima);
        assertThat(risposta).doesNotContain("Gennaro Esposito", "SPSGNR70A01F839K", "7654321",
                descrizione.testo());
        assertThat(log.getAll()).contains(guasto.motivo);
        assertNessunaTraccia(log, "Gennaro Esposito", "SPSGNR70A01F839K", "7654321");

        // Il messaggio permette di riprovare: tornato il servizio, un nuovo invio va a buon fine e salva il testo
        // oscurato.
        RizzoPiiDiProva.comportamento(Comportamento.RISPONDE);
        RizzoPiiDiProva.stato(200);
        RizzoPiiDiProva.corpo(descrizione.risposta());
        UUID id = inviaConSuccesso(descrizione.testo());
        assertThat(descrizioneSalvata(id))
                .isEqualTo("Trasporto per [Persona 1], codice fiscale [Codice fiscale 1], tel. [Telefono 1]");
        assertNessunaTraccia(log, "Gennaro Esposito", "SPSGNR70A01F839K", "7654321");
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Supporto
    // ---------------------------------------------------------------------------------------------------------------

    /** Dato riconosciuto dal modello: tipo, segnaposto del servizio e valore nel testo originale. */
    private record Dato(String label, String ph, String valore) {
    }

    /** Descrizione sintetica e risposta coerente del servizio, costruite dalle stesse parti. */
    private record Descrizione(String testo, String risposta) {
    }

    private static Descrizione descrizione(Object... parti) {
        var testo = new StringBuilder();
        var segmenti = new ArrayList<String>();
        for (Object parte : parti) {
            switch (parte) {
                case String t -> {
                    testo.append(t);
                    segmenti.add("{\"t\":\"" + json(t) + "\"}");
                }
                case Dato dato -> {
                    testo.append(dato.valore());
                    segmenti.add("{\"label\":\"" + dato.label() + "\",\"ph\":\"" + dato.ph()
                            + "\",\"src\":\"modello\"}");
                }
                default -> throw new IllegalArgumentException("Parte non prevista: " + parte);
            }
        }
        return new Descrizione(testo.toString(),
                "{\"segments\":[" + String.join(",", segmenti) + "],\"mapping\":{}}");
    }

    private static String json(String testo) {
        return testo.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private String corpoInvio(String campoDescrizione) {
        return "{\"misuraId\":" + m01 + ",\"tipoDestinatario\":\"PERSONA\",\"comuneCodice\":\"napoli\""
                + campoDescrizione + "}";
    }

    private String corpoConDescrizione(String testo) {
        return corpoInvio(",\"description\":\"" + json(testo) + "\"");
    }

    private ResultActions invia(String corpo, String riferimento) throws Exception {
        return mvc.perform(post("/api/richieste").contentType(MediaType.APPLICATION_JSON).content(corpo)
                .header("Idempotency-Key", riferimento)
                .with(lettore(titolare, "OPT")).with(csrf()));
    }

    private UUID inviaConSuccesso(String testo) throws Exception {
        String corpo = invia(corpoConDescrizione(testo), UUID.randomUUID().toString())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return UUID.fromString(JsonPath.read(corpo, "$.id"));
    }

    private static RequestPostProcessor lettore(UUID account, String ruolo) {
        return user(account.toString()).roles(ruolo);
    }

    private String pagina(UUID id, RequestPostProcessor lettore) throws Exception {
        return mvc.perform(get("/richieste/{id}", id).with(lettore))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String descrizioneSalvata(UUID id) {
        return jdbc.queryForObject("select description from richieste where id = ?", String.class, id);
    }

    private int righe() {
        return jdbc.queryForObject("select count(*) from richieste", Integer.class);
    }

    /** Nessun valore originale nei log né in alcuna colonna di testo dello schema, non solo nelle richieste. */
    private void assertNessunaTraccia(CapturedOutput log, String... valori) {
        assertThat(log.getAll()).doesNotContain(valori);
        for (String valore : valori) {
            assertThat(colonneCheContengono(valore)).as("colonne del database con «%s»", valore).isEmpty();
        }
    }

    private List<String> colonneCheContengono(String valore) {
        List<Map<String, Object>> colonne = jdbc.queryForList("""
                select c.table_name, c.column_name
                from information_schema.columns c
                join information_schema.tables t
                  on t.table_schema = c.table_schema and t.table_name = c.table_name
                where c.table_schema = current_schema()
                  and t.table_type = 'BASE TABLE'
                  and c.data_type in ('text', 'character varying', 'character', 'json', 'jsonb')
                """);
        List<String> trovate = new ArrayList<>();
        for (var colonna : colonne) {
            String tabella = (String) colonna.get("table_name");
            String nome = (String) colonna.get("column_name");
            Integer occorrenze = jdbc.queryForObject(
                    "select count(*) from \"" + tabella + "\" where \"" + nome + "\"::text like ?",
                    Integer.class, "%" + valore + "%");
            if (occorrenze != null && occorrenze > 0) {
                trovate.add(tabella + "." + nome);
            }
        }
        return trovate;
    }
}
