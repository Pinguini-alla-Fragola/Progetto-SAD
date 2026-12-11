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
import java.util.LinkedHashMap;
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

import it.unina.picus.richieste.web.RizzoPiiDiProva.Comportamento;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import tools.jackson.databind.json.JsonMapper;

/**
 * Le preferenze di una proposta di appuntamento passano dallo stesso oscuramento della descrizione: i dati personali
 * diventano segnaposto prima del salvataggio, e senza servizio la proposta non si registra.
 *
 * <p>Proposte via HTTP, PostgreSQL 17 in Docker e servizio RizzoPII simulato ({@link RizzoPiiDiProva}, lo stesso
 * contesto di {@link MotivoAnnullamentoOscuratoIntegrazioneTest}). Dati sintetici. I controlli di mancata
 * persistenza scorrono ogni colonna di testo dello schema, oltre ai log e alle risposte HTTP.</p>
 */
@IntegrazionePostgresql
@Import(RizzoPiiDiProva.Configurazione.class)
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Oscuramento delle preferenze delle proposte di appuntamento prima della persistenza")
class PreferenzeProposteOscurateIntegrazioneTest {

    private static final String PROPOSTE = "/api/richieste/{id}/proposte";
    private static final String MESSAGGIO_RIPROVA =
            "Non riusciamo a inviare la proposta in questo momento: riprova tra qualche minuto";
    private static final Instant INVIATA_IL = Instant.parse("2026-12-01T09:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Preferenze con un nome che riconosce il modello e un telefono che riconoscono i controlli sui formati. */
    private static final String PREFERENZE = "Citofonare alla signora Maria Esposito, oppure chiamare il 333 1234567";
    private static final String RISPOSTA_MODELLO = """
            {"segments":[{"t":"Citofonare alla signora "},{"label":"FULLNAME","ph":"[FULLNAME_1]","src":"modello"},\
            {"t":", oppure chiamare il 333 1234567"}],"mapping":{}}""";
    private static final String PREFERENZE_OSCURATE = "Citofonare alla signora [Persona 1], oppure chiamare il "
            + "[Telefono 1]";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private UUID titolare;
    private UUID banco;
    private UUID erogatrice;

    @BeforeEach
    void prepara() {
        RizzoPiiDiProva.azzera(RISPOSTA_MODELLO);
        oscuramento(true);
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        titolare = dati.opt("OPT titolare", "napoli");
        erogatrice = dati.opt("OPT erogatrice", "napoli");
        banco = dati.banco("Banco");
    }

    @Test
    @DisplayName("Il Banco propone con un nome e un telefono: database, scambio e pagina hanno i segnaposto")
    void preferenzeOscuratePrimaDelSalvataggio(CapturedOutput log) throws Exception {
        UUID id = richiestaInProgrammazione();

        proponi(id, banco, "BANCO", proposta(null, PREFERENZE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.proposte[0].preferenze").value(PREFERENZE_OSCURATE));

        assertThat(preferenze(id)).containsExactly(PREFERENZE_OSCURATE);
        mvc.perform(get(PROPOSTE, id).with(attore(erogatrice, "OPT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.proposte[0].preferenze").value(PREFERENZE_OSCURATE));
        assertThat(pagina(id, attore(erogatrice, "OPT"))).doesNotContain("Maria Esposito");
        assertThat(RizzoPiiDiProva.ricevuti()).hasSize(1);
        assertThat(RizzoPiiDiProva.ultimoRicevuto()).contains("\"text\":\"" + PREFERENZE + "\"");
        assertNessunaTraccia(log, "Maria Esposito", "1234567");
    }

    @Test
    @DisplayName("Senza preferenze il servizio non è interrogato; la controproposta dell'erogatore è oscurata")
    void controPropostaDellErogatoreOscurata(CapturedOutput log) throws Exception {
        UUID id = richiestaInProgrammazione();
        RizzoPiiDiProva.stato(500);

        proponi(id, banco, "BANCO", proposta(null, "   ")).andExpect(status().isOk());
        assertThat(RizzoPiiDiProva.ricevuti()).as("una proposta senza preferenze non interroga il servizio").isEmpty();

        RizzoPiiDiProva.azzera(RISPOSTA_MODELLO);
        proponi(id, erogatrice, "OPT", proposta(1, PREFERENZE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.proposte[0].autore").value("EROGATORE"))
                .andExpect(jsonPath("$.proposte[0].preferenze").value(PREFERENZE_OSCURATE));

        assertThat(preferenze(id)).containsExactly(null, PREFERENZE_OSCURATE);
        assertNessunaTraccia(log, "Maria Esposito", "1234567");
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
    @DisplayName("Servizio guasto o lento: 503, nessuna proposta, nessun avviso e nessuna traccia; poi si riprova")
    void servizioGuastoNonPropone(Guasto guasto, CapturedOutput log) throws Exception {
        UUID id = richiestaInProgrammazione();
        guasto.applica();

        String risposta = proponi(id, banco, "BANCO", proposta(null, PREFERENZE))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codice").value("PREFERENZE_NON_REGISTRABILI"))
                .andExpect(jsonPath("$.messaggio").value(MESSAGGIO_RIPROVA))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(preferenze(id)).isEmpty();
        assertThat(avvisiProposta(id)).isZero();
        assertThat(risposta).doesNotContain("Maria Esposito", "1234567");
        assertThat(log.getAll()).contains("Testo non oscurato, salvataggio rifiutato: " + guasto.causa);
        assertNessunaTraccia(log, "Maria Esposito", "1234567");

        RizzoPiiDiProva.azzera(RISPOSTA_MODELLO);
        proponi(id, banco, "BANCO", proposta(null, PREFERENZE)).andExpect(status().isOk());
        assertThat(preferenze(id)).containsExactly(PREFERENZE_OSCURATE);
        assertThat(avvisiProposta(id)).isOne();
    }

    @Test
    @DisplayName("Chi non partecipa, trattativa chiusa o campo non valido: rifiuto senza interrogare il servizio")
    void propostaNonAmmessaSenzaChiamata() throws Exception {
        UUID id = richiestaInProgrammazione();
        UUID presaInCarico = dati.richiesta(titolare, m01, "napoli", "PRESA_IN_CARICO", INVIATA_IL);

        proponi(id, titolare, "OPT", proposta(null, PREFERENZE)).andExpect(status().isForbidden());
        proponi(presaInCarico, banco, "BANCO", proposta(null, PREFERENZE)).andExpect(status().isConflict());
        Map<String, Object> passata = proposta(null, PREFERENZE);
        passata.put("dataOra", "2020-03-14T10:30");
        proponi(id, banco, "BANCO", passata).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.dataOra").exists());
        proponi(id, banco, "BANCO", proposta(null, "y".repeat(501))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.preferenze").exists());

        assertThat(preferenze(id)).isEmpty();
        assertThat(RizzoPiiDiProva.ricevuti()).isEmpty();
    }

    @Test
    @DisplayName("Scambio cambiato dopo la lettura e servizio guasto: 409 senza interrogare il servizio")
    void scambioCambiatoSenzaChiamata(CapturedOutput log) throws Exception {
        UUID id = richiestaInProgrammazione();
        RizzoPiiDiProva.stato(500);

        // La prima proposta spetta al Banco.
        proponi(id, erogatrice, "OPT", proposta(null, PREFERENZE)).andExpect(status().isConflict());
        proponi(id, banco, "BANCO", proposta(null, null)).andExpect(status().isOk());
        proponi(id, erogatrice, "OPT", proposta(1, null)).andExpect(status().isOk());
        // Il Banco ha ancora davanti la sua prima proposta: la controproposta dell'erogatore l'ha superata.
        proponi(id, banco, "BANCO", proposta(1, PREFERENZE)).andExpect(status().isConflict());

        assertThat(preferenze(id)).containsExactly(null, null);
        assertThat(RizzoPiiDiProva.ricevuti()).isEmpty();
        assertNessunaTraccia(log, "Maria Esposito", "1234567");

        RizzoPiiDiProva.azzera(RISPOSTA_MODELLO);
        proponi(id, banco, "BANCO", proposta(3, PREFERENZE)).andExpect(status().isOk());
        assertThat(preferenze(id)).containsExactly(null, null, PREFERENZE_OSCURATE);
    }

    @Test
    @DisplayName("Misura non più abilitata al remoto e servizio guasto: 409 senza interrogare il servizio")
    void misuraNonPiuAbilitataAlRemotoSenzaChiamata(CapturedOutput log) throws Exception {
        long misuraRemota = dati.misura("M04");
        dati.abilitaADistanza(misuraRemota);
        UUID centroPicus = dati.operatore("Centro PICUS", "INTERNO_BANCO", DatiSintetici.COMUNE_LONTANO, true,
                misuraRemota);
        UUID id = dati.richiesta(titolare, misuraRemota, "napoli", "IN_PROGRAMMAZIONE", INVIATA_IL);
        jdbc.update("update richieste set erogatore_id = ?, erogatore_ambito = 'CENTRO_PICUS_A_DISTANZA' where id = ?",
                centroPicus, id);
        jdbc.update("update catalogo_misure set erogabile_a_distanza = false where id = ?", misuraRemota);
        RizzoPiiDiProva.stato(500);

        proponi(id, banco, "BANCO", aDistanza(null)).andExpect(status().isConflict());
        proponi(id, banco, "BANCO", aDistanza(PREFERENZE)).andExpect(status().isConflict());

        assertThat(preferenze(id)).isEmpty();
        assertThat(RizzoPiiDiProva.ricevuti()).isEmpty();
        assertNessunaTraccia(log, "Maria Esposito", "1234567");
    }

    @Test
    @DisplayName("Oscurate, le preferenze possono superare i 500 caratteri scritti e si salvano per intero")
    void segnapostoOltreIlLimite() throws Exception {
        UUID id = richiestaInProgrammazione();
        String scritte = "y".repeat(493) + " Ugo Bo";
        RizzoPiiDiProva.corpo("{\"segments\":[{\"t\":\"" + "y".repeat(493) + " \"},"
                + "{\"label\":\"FULLNAME\",\"ph\":\"[FULLNAME_1]\",\"src\":\"modello\"}],\"mapping\":{}}");

        proponi(id, banco, "BANCO", proposta(null, scritte)).andExpect(status().isOk());

        assertThat(preferenze(id)).singleElement().asString().hasSize(505).endsWith(" [Persona 1]");
    }

    @Test
    @DisplayName("Con l'oscuramento disattivato le preferenze si salvano come scritte, ma senza identificativi")
    void oscuramentoDisattivato() throws Exception {
        oscuramento(false);
        UUID conNome = richiestaInProgrammazione();
        UUID conTelefono = richiestaInProgrammazione();

        proponi(conNome, banco, "BANCO", proposta(null, "Citofonare alla signora Maria Esposito"))
                .andExpect(status().isOk());
        proponi(conTelefono, banco, "BANCO", proposta(null, PREFERENZE)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.preferenze", startsWith("Togli email, telefoni")));

        assertThat(preferenze(conNome)).containsExactly("Citofonare alla signora Maria Esposito");
        assertThat(preferenze(conTelefono)).isEmpty();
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

    /** Richiesta assegnata all'erogatrice nel suo comune, con le proposte aperte. */
    private UUID richiestaInProgrammazione() {
        UUID id = dati.richiesta(titolare, m01, "napoli", "IN_PROGRAMMAZIONE", INVIATA_IL);
        jdbc.update("update richieste set erogatore_id = ?, erogatore_ambito = 'STESSO_COMUNE' where id = ?",
                erogatrice, id);
        return id;
    }

    /** Proposta in presenza; {@code revisione} è quella letta dallo scambio, assente prima della prima proposta. */
    private static Map<String, Object> proposta(Integer revisione, String preferenze) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        if (revisione != null) {
            corpo.put("revisione", revisione);
        }
        corpo.put("modalita", "IN_PRESENZA");
        corpo.put("dataOra", "2030-03-14T10:30");
        corpo.put("luogo", "Sede di prova, via Sintetica 1");
        corpo.put("preferenze", preferenze);
        return corpo;
    }

    /** Prima proposta a distanza, senza luogo. */
    private static Map<String, Object> aDistanza(String preferenze) {
        Map<String, Object> corpo = proposta(null, preferenze);
        corpo.put("modalita", "A_DISTANZA");
        corpo.remove("luogo");
        return corpo;
    }

    private ResultActions proponi(UUID id, UUID account, String ruolo, Map<String, Object> corpo) throws Exception {
        return mvc.perform(post(PROPOSTE, id).with(attore(account, ruolo)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(corpo)));
    }

    private static RequestPostProcessor attore(UUID account, String ruolo) {
        return user(account.toString()).roles(ruolo);
    }

    private String pagina(UUID id, RequestPostProcessor lettore) throws Exception {
        return mvc.perform(get("/richieste/{id}", id).with(lettore))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** Preferenze delle proposte registrate, dalla prima. */
    private List<String> preferenze(UUID id) {
        return jdbc.queryForList("select preferenze from richieste_proposte where richiesta_id = ? order by numero",
                String.class, id);
    }

    private int avvisiProposta(UUID id) {
        return jdbc.queryForObject("""
                select count(*) from comunicazioni_avvisi_operativi
                where richiesta_id = ? and tipo = 'PROPOSTA_APPUNTAMENTO'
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
