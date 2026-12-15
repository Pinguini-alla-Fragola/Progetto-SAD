package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import it.unina.picus.richieste.api.PraticaCambiataException;
import it.unina.picus.richieste.api.VersioneVista;
import it.unina.picus.richieste.web.RizzoPiiDiProva.Comportamento;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Il motivo dell'annullamento passa dallo stesso oscuramento della descrizione (#257): i dati personali diventano
 * segnaposto prima del salvataggio, e senza servizio la richiesta non si annulla.
 *
 * <p>Annullamento via HTTP, PostgreSQL 17 in Docker e servizio RizzoPII simulato ({@link RizzoPiiDiProva}, lo stesso
 * contesto di {@link OscuramentoPrimaDellaPersistenzaIntegrazioneTest}). Dati sintetici. I controlli di mancata
 * persistenza scorrono ogni colonna di testo dello schema, oltre ai log e alle risposte HTTP.</p>
 */
@IntegrazionePostgresql
@Tag("task-553")
@Import(RizzoPiiDiProva.Configurazione.class)
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Oscuramento del motivo dell'annullamento prima della persistenza (#257)")
class MotivoAnnullamentoOscuratoIntegrazioneTest {

    private static final String ANNULLAMENTO = "/api/richieste/{id}/annullamento";
    private static final String MESSAGGIO_RIPROVA =
            "Non riusciamo ad annullare la richiesta in questo momento: riprova tra qualche minuto";
    private static final Instant INVIATA_IL = Instant.parse("2026-12-01T09:00:00Z");

    /** Motivo con un nome che riconosce il modello e un telefono che riconoscono i controlli sui formati. */
    private static final String MOTIVO = "La signora Maria Esposito ha rinunciato, richiamare al 333 1234567";
    private static final String RISPOSTA_MODELLO = """
            {"segments":[{"t":"La signora "},{"label":"FULLNAME","ph":"[FULLNAME_1]","src":"modello"},\
            {"t":" ha rinunciato, richiamare al 333 1234567"}],"mapping":{}}""";
    private static final String MOTIVO_OSCURATO = "La signora [Persona 1] ha rinunciato, richiamare al [Telefono 1]";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private UUID titolare;
    private UUID banco;

    @BeforeEach
    void prepara() {
        RizzoPiiDiProva.azzera(RISPOSTA_MODELLO);
        oscuramento(true);
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        titolare = dati.opt("OPT titolare", "napoli");
        banco = dati.banco("Banco");
    }

    @Test
    @DisplayName("Il Banco annulla con un nome e un telefono: database, riepilogo e pagina hanno i segnaposto")
    void motivoOscuratoPrimaDelSalvataggio(CapturedOutput log) throws Exception {
        UUID id = richiesta("PRESA_IN_CARICO");

        annulla(id, banco, "BANCO", MOTIVO).andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("ANNULLATA"));

        assertThat(motivo(id)).isEqualTo(MOTIVO_OSCURATO);
        mvc.perform(get(ANNULLAMENTO, id).with(attore(titolare, "OPT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.motivo").value(MOTIVO_OSCURATO));
        assertThat(pagina(id, attore(titolare, "OPT"))).contains(MOTIVO_OSCURATO).doesNotContain("Maria Esposito");
        assertThat(RizzoPiiDiProva.ricevuti()).hasSize(1);
        assertThat(RizzoPiiDiProva.ultimoRicevuto()).contains("\"text\":\"" + MOTIVO + "\"");
        assertNessunaTraccia(log, "Maria Esposito", "1234567");
    }

    @Test
    @DisplayName("Da Creata la OPT titolare annulla con un motivo facoltativo, oscurato anch'esso")
    void motivoFacoltativoOscurato(CapturedOutput log) throws Exception {
        UUID id = richiesta("CREATA");

        annulla(id, titolare, "OPT", MOTIVO).andExpect(status().isOk());

        assertThat(motivo(id)).isEqualTo(MOTIVO_OSCURATO);
        assertNessunaTraccia(log, "Maria Esposito", "1234567");
    }

    @Test
    @DisplayName("Un motivo senza dati personali rimane leggibile per la OPT titolare")
    void motivoSenzaIdentificativi() throws Exception {
        UUID id = richiesta("PRESA_IN_CARICO");
        String testo = "La misura non è più necessaria";
        RizzoPiiDiProva.corpo("""
                {"segments":[{"t":"La misura non è più necessaria"}],"mapping":{}}""");

        annulla(id, banco, "BANCO", testo).andExpect(status().isOk());

        mvc.perform(get(ANNULLAMENTO, id).with(attore(titolare, "OPT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.motivo").value(testo));
        assertThat(RizzoPiiDiProva.ricevuti()).as("passaggio dall'oscuratore attivo").hasSize(1);
    }

    @Test
    @DisplayName("Il motivo scritto dall'operatore assegnato è oscurato per il Banco e resta nascosto all'operatore")
    void motivoDellErogatore(CapturedOutput log) throws Exception {
        UUID operatore = dati.operatore("Operatore", "INTERNO_BANCO", "napoli", false, m01);
        UUID id = inProgrammazione(operatore);

        annulla(id, operatore, "OPERATORE", MOTIVO).andExpect(status().isOk());

        mvc.perform(get(ANNULLAMENTO, id).with(attore(banco, "BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.motivo").value(MOTIVO_OSCURATO));
        mvc.perform(get(ANNULLAMENTO, id).with(attore(operatore, "OPERATORE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.motivo").doesNotExist());
        assertNessunaTraccia(log, "Maria Esposito", "1234567");
    }

    @Test
    @DisplayName("Dopo il guasto la OPT può rinunciare al testo facoltativo senza lasciare tracce del primo tentativo")
    void ritentoSenzaTesto(CapturedOutput log) throws Exception {
        UUID id = richiesta("CREATA");
        RizzoPiiDiProva.stato(503);
        annulla(id, titolare, "OPT", MOTIVO).andExpect(status().isServiceUnavailable());

        mvc.perform(post(ANNULLAMENTO, id).with(attore(titolare, "OPT")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("ANNULLATA"));

        assertThat(motivo(id)).as("il testo scartato non viene recuperato").isNull();
        assertThat(RizzoPiiDiProva.ricevuti()).as("una sola richiesta con testo").hasSize(1);
        assertThat(avvisiAnnullamento(id)).as("solo l'avviso al Banco").isOne();
        assertNessunaTraccia(log, "Maria Esposito", "1234567");
    }

    @Test
    @DisplayName("Con il servizio fuori uso la revoca dell'operatore annulla comunque con il motivo di sistema")
    void revocaDuranteIlDisservizio() throws Exception {
        UUID operatore = dati.operatore("Operatore", "INTERNO_BANCO", "napoli", false, m01);
        UUID id = inProgrammazione(operatore);
        RizzoPiiDiProva.stato(503);

        mvc.perform(post("/api/operatori/{id}/revoca", operatore).with(attore(banco, "BANCO")).with(csrf()))
                .andExpect(status().isOk());

        assertThat(dati.stato(id)).as("stato dopo la revoca").isEqualTo("ANNULLATA");
        assertThat(motivo(id)).as("motivo di sistema").isEqualTo("Revoca dell'utenza dell'erogatore assegnato");
        assertThat(RizzoPiiDiProva.ricevuti()).as("nessun testo libero da elaborare").isEmpty();
    }

    /** Guasti del servizio di oscuramento, con la causa attesa nel log. */
    enum Guasto {
        ERRORE_HTTP("risposta HTTP 500"),
        TIMEOUT("nessuna risposta entro 1000 ms"),
        RISPOSTA_INCOERENTE("risposta incoerente con il testo inviato");

        private final String causa;

        Guasto(String causa) {
            this.causa = causa;
        }

        void applica() {
            switch (this) {
                case ERRORE_HTTP -> RizzoPiiDiProva.stato(500);
                case TIMEOUT -> RizzoPiiDiProva.comportamento(Comportamento.LENTO);
                case RISPOSTA_INCOERENTE -> RizzoPiiDiProva.corpo(
                        "{\"segments\":[{\"t\":\"Un altro testo \"},"
                        + "{\"label\":\"FULLNAME\",\"ph\":\"[FULLNAME_1]\"}]}");
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Guasto.class)
    @DisplayName("Servizio guasto o lento: 503, pratica invariata, nessun avviso e nessuna traccia; poi si riprova")
    void servizioGuastoNonAnnulla(Guasto guasto, CapturedOutput log) throws Exception {
        UUID id = richiesta("PRESA_IN_CARICO");
        Map<String, Object> prima = riga(id);
        guasto.applica();

        String risposta = annulla(id, banco, "BANCO", MOTIVO)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codice").value("MOTIVO_NON_REGISTRABILE"))
                .andExpect(jsonPath("$.messaggio").value(MESSAGGIO_RIPROVA))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(riga(id)).isEqualTo(prima);
        assertThat(avvisiAnnullamento(id)).isZero();
        assertThat(risposta).doesNotContain("Maria Esposito", "1234567");
        assertThat(log.getAll()).contains("Testo non oscurato, salvataggio rifiutato: " + guasto.causa);
        assertNessunaTraccia(log, "Maria Esposito", "1234567");

        RizzoPiiDiProva.azzera(RISPOSTA_MODELLO);
        annulla(id, banco, "BANCO", MOTIVO).andExpect(status().isOk());
        assertThat(motivo(id)).isEqualTo(MOTIVO_OSCURATO);
    }

    @Test
    @DisplayName("Stato visto superato e servizio guasto: 409 prima dell'oscuramento, che non è interrogato")
    void statoVistoSuperatoSenzaChiamata(CapturedOutput log) throws Exception {
        UUID id = richiesta("PRESA_IN_CARICO");
        Map<String, Object> prima = riga(id);
        RizzoPiiDiProva.stato(500);

        annulla(id, banco, "BANCO", MOTIVO, "CREATA")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codice").value(PraticaCambiataException.CODICE))
                .andExpect(jsonPath("$.messaggio").value(VersioneVista.PRATICA_CAMBIATA));

        assertThat(riga(id)).isEqualTo(prima);
        assertThat(avvisiAnnullamento(id)).isZero();
        assertThat(RizzoPiiDiProva.ricevuti()).isEmpty();
        assertNessunaTraccia(log, "Maria Esposito", "1234567");

        RizzoPiiDiProva.azzera(RISPOSTA_MODELLO);
        annulla(id, banco, "BANCO", MOTIVO, "PRESA_IN_CARICO").andExpect(status().isOk());
        assertThat(motivo(id)).isEqualTo(MOTIVO_OSCURATO);
    }

    @Test
    @DisplayName("Senza motivo, da Creata, il servizio non è interrogato e la richiesta si annulla anche se è guasto")
    void senzaMotivoNessunaChiamata() throws Exception {
        UUID id = richiesta("CREATA");
        RizzoPiiDiProva.stato(500);

        annulla(id, titolare, "OPT", "   ").andExpect(status().isOk());

        assertThat(dati.stato(id)).isEqualTo("ANNULLATA");
        assertThat(motivo(id)).isNull();
        assertThat(RizzoPiiDiProva.ricevuti()).isEmpty();
    }

    @Test
    @DisplayName("La ripetizione su una pratica già Annullata risponde con l'esito senza interrogare il servizio")
    void ripetizioneSenzaChiamata() throws Exception {
        UUID id = richiesta("PRESA_IN_CARICO");
        annulla(id, banco, "BANCO", MOTIVO).andExpect(status().isOk());
        RizzoPiiDiProva.stato(500);

        annulla(id, banco, "BANCO", "Un altro motivo per Mario Rossi").andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("ANNULLATA"));

        assertThat(motivo(id)).as("primo motivo conservato").isEqualTo(MOTIVO_OSCURATO);
        assertThat(RizzoPiiDiProva.ricevuti()).as("nessun altro trattamento").hasSize(1);
        assertThat(avvisiAnnullamento(id)).as("un solo avviso alla OPT titolare").isOne();
    }

    @Test
    @DisplayName("Un motivo troppo lungo è rifiutato prima di interrogare il servizio")
    void motivoTroppoLungoSenzaChiamata() throws Exception {
        UUID id = richiesta("PRESA_IN_CARICO");

        annulla(id, banco, "BANCO", "x".repeat(501)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.motivo").value("Il motivo può contenere al massimo 500 caratteri"));

        assertThat(dati.stato(id)).isEqualTo("PRESA_IN_CARICO");
        assertThat(RizzoPiiDiProva.ricevuti()).isEmpty();
    }

    @Test
    @DisplayName("Con l'oscuramento disattivato il motivo si salva come scritto, ma senza identificativi")
    void oscuramentoDisattivato() throws Exception {
        oscuramento(false);
        UUID conNome = richiesta("PRESA_IN_CARICO");
        UUID conTelefono = richiesta("PRESA_IN_CARICO");

        annulla(conNome, banco, "BANCO", "La signora Maria Esposito ha rinunciato").andExpect(status().isOk());
        annulla(conTelefono, banco, "BANCO", MOTIVO).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.motivo", startsWith("Togli email, telefoni")));

        assertThat(motivo(conNome)).isEqualTo("La signora Maria Esposito ha rinunciato");
        assertThat(dati.stato(conTelefono)).isEqualTo("PRESA_IN_CARICO");
        assertThat(RizzoPiiDiProva.ricevuti()).isEmpty();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Supporto
    // ---------------------------------------------------------------------------------------------------------------

    private void oscuramento(boolean attivo) {
        jdbc.update("""
                update richieste_impostazioni_privacy
                set oscuramento_attivo = ?, versione_record = 0, aggiornata_il = null, aggiornata_da = null
                """, attivo);
    }

    private UUID richiesta(String stato) {
        return dati.richiesta(titolare, m01, "napoli", stato, INVIATA_IL);
    }

    private UUID inProgrammazione(UUID operatore) {
        UUID id = richiesta("PRESA_IN_CARICO");
        jdbc.update("""
                update richieste set stato = 'IN_PROGRAMMAZIONE', erogatore_id = ?, erogatore_ambito = 'STESSO_COMUNE'
                where id = ?
                """, operatore, id);
        return id;
    }

    private ResultActions annulla(UUID id, UUID account, String ruolo, String motivo) throws Exception {
        return mvc.perform(comando(id, account, ruolo, motivo));
    }

    /** Annulla dichiarando con {@code If-Match} lo stato che mostrava la pagina. */
    private ResultActions annulla(UUID id, UUID account, String ruolo, String motivo, String statoVisto)
            throws Exception {
        return mvc.perform(comando(id, account, ruolo, motivo).header(HttpHeaders.IF_MATCH, "\"" + statoVisto + "\""));
    }

    private MockHttpServletRequestBuilder comando(UUID id, UUID account, String ruolo, String motivo) {
        return post(ANNULLAMENTO, id).with(attore(account, ruolo)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"" + motivo.replace("\"", "\\\"") + "\"}");
    }

    private static RequestPostProcessor attore(UUID account, String ruolo) {
        return user(account.toString()).roles(ruolo);
    }

    private String pagina(UUID id, RequestPostProcessor lettore) throws Exception {
        return mvc.perform(get("/richieste/{id}", id).with(lettore))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String motivo(UUID id) {
        return jdbc.queryForObject("select motivo_annullamento from richieste where id = ?", String.class, id);
    }

    private Map<String, Object> riga(UUID id) {
        return new HashMap<>(jdbc.queryForMap("select * from richieste where id = ?", id));
    }

    private int avvisiAnnullamento(UUID id) {
        return jdbc.queryForObject("""
                select count(*) from comunicazioni_avvisi_operativi
                where richiesta_id = ? and tipo = 'RICHIESTA_ANNULLATA'
                """, Integer.class, id);
    }

    /** Nessun valore originale nei log né in alcuna colonna di testo dello schema. */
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
