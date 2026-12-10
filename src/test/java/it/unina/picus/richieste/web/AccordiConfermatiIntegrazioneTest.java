package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Test di integrazione della #327 sulla conferma e sulla conservazione degli accordi (story #264, criteri 3, 4 e
 * 5), con le API HTTP, la catena di sicurezza e PostgreSQL 17.
 *
 * A differenza dei test black box, qui si osservano le righe di PostgreSQL. I test provano che nessuna colonna dello
 * schema migrato parla ancora di fasce o ricorrenze, che la data scritta dal Banco si salva come istante esatto, che
 * le operazioni successive su offerta e catalogo non scrivono sulla riga della richiesta, che una conferma respinta
 * non lascia scritture parziali né avvisi, che quella accettata avvisa titolare ed erogatore, e che i vincoli della
 * V14 impediscono a PostgreSQL di tenere un accordo incoerente con lo stato o con la modalità. L'aggiornamento di un
 * database che aveva ancora le fasce (passaggio da V65 a V66) è provato a parte da MigrazioneRimozioneFasceTest;
 * l'eliminazione della tabella da RimozioneFasceTest (#443).
 *
 * La pratica In programmazione si prepara direttamente nel database, perché il flusso completo dall'invio
 * all'assegnazione è già percorso nei test black box; l'account è simulato con l'UUID del proprio utente, che
 * esiste nel database con lo stesso ruolo, e ogni comando porta il token CSRF.
 *
 * Esecuzione: tag task-327; richiede Docker attivo per PostgreSQL 17.
 */
@IntegrazionePostgresql
@Tag("task-327")
@DisplayName("#327 Conferma e conservazione degli accordi: integrazione su HTTP e PostgreSQL")
class AccordiConfermatiIntegrazioneTest {

    private static final String SELEZIONE_RIGA = """
            select stato, erogatore_id, erogatore_ambito, accordo_modalita, accordo_data_ora, accordo_luogo,
                   accordo_nome_referente, accordo_cognome_referente, accordo_telefono_referente, accordo_link
            from richieste where id = ?
            """;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long misura;
    private UUID titolare;
    private UUID erogatrice;
    private RequestPostProcessor comeBanco;
    private RequestPostProcessor comeErogatrice;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        misura = dati.misura("M01");
        UUID banco = dati.banco("Banco della #327");
        titolare = dati.opt("OPT titolare", "napoli");
        erogatrice = dati.opt("OPT erogatrice", "napoli");
        dati.offerta(erogatrice, misura);
        comeBanco = user(banco.toString()).roles("BANCO");
        comeErogatrice = user(erogatrice.toString()).roles("OPT");
    }

    @Test
    @DisplayName("Dopo le migrazioni nessuna colonna, accordo compreso, riferisce fasce, ricorrenze od occorrenze")
    void colonneSenzaFasce() {
        assertThat(jdbc.queryForList("""
                select column_name from information_schema.columns
                where table_schema = current_schema() and table_name = 'richieste'
                  and column_name like 'accordo\\_%' escape '\\'
                """, String.class)).as("colonne dell'accordo presenti").isNotEmpty();
        assertThat(jdbc.queryForList("""
                select table_name || '.' || column_name from information_schema.columns
                where table_schema = current_schema()
                  and (column_name like '%fasc%' or column_name like '%occorrenz%' or column_name like '%ricorrenz%')
                """, String.class)).isEmpty();
    }

    @Test
    @DisplayName("La data scritta dal Banco senza fuso è salvata come istante di Roma, al microsecondo, con i soli campi della modalità")
    void confermaSalvataSuPostgresql() throws Exception {
        UUID richiesta = inProgrammazione(erogatrice, "STESSO_COMUNE");

        conferma(richiesta, inPresenza("2030-03-17T06:47:12.345678")).andExpect(status().isOk());

        Map<String, Object> riga = riga(richiesta);
        assertThat(riga).containsEntry("stato", "CONFERMATA")
            .containsEntry("erogatore_id", erogatrice)
            .containsEntry("erogatore_ambito", "STESSO_COMUNE")
            .containsEntry("accordo_modalita", "IN_PRESENZA")
            .containsEntry("accordo_luogo", "Sede di prova, via Sintetica 1")
            .containsEntry("accordo_link", null);
        assertThat(((Timestamp) riga.get("accordo_data_ora")).toInstant())
            .isEqualTo(Instant.parse("2030-03-17T05:47:12.345678Z"));
    }

    @ParameterizedTest(name = "il campo {0} delle fasce rimosse non lascia scritture né avvisi")
    @ValueSource(strings = {"fasciaId", "istanteFascia"})
    @DisplayName("Una conferma con un campo delle fasce è respinta per intero")
    void confermaRespintaSenzaScritture(String campo) throws Exception {
        UUID richiesta = inProgrammazione(erogatrice, "STESSO_COMUNE");
        Map<String, Object> prima = riga(richiesta);
        int avvisiPrima = avvisi(richiesta);

        conferma(richiesta, inPresenza("2030-03-17T06:47").replace("{", "{\"" + campo + "\": 1, "))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi.accordo").value("Usa solo i campi della conferma"))
            .andExpect(jsonPath("$.campi.length()").value(1));

        assertThat(riga(richiesta)).isEqualTo(prima);
        assertThat(avvisi(richiesta)).isEqualTo(avvisiPrima);
        assertThat(destinatariAccordoConfermato(richiesta)).isEmpty();
        conferma(richiesta, inPresenza("2030-03-17T06:47")).andExpect(status().isOk());
        assertThat(destinatariAccordoConfermato(richiesta)).as("la conferma accettata avvisa titolare ed erogatrice")
            .containsExactlyInAnyOrder(titolare, erogatrice);
    }

    @Test
    @DisplayName("Un accordo confermato resta identico dopo ritiro, nuova dichiarazione dell'offerta e disattivazione della misura")
    void accordoConfermatoConservato() throws Exception {
        UUID richiesta = dati.appuntamento(titolare, misura, erogatrice, Instant.parse("2030-04-02T08:00:00Z"),
            "CONFERMATA");
        Map<String, Object> approvato = riga(richiesta);

        mvc.perform(delete("/api/catalogo/offerte-opt/misure/{id}", misura).with(comeErogatrice).with(csrf()))
            .andExpect(status().isNoContent());
        assertThat(rigaOfferta()).containsEntry("attiva", false);
        assertThat(riga(richiesta)).as("dopo il ritiro").isEqualTo(approvato);

        mvc.perform(put("/api/catalogo/offerte-opt/misure/{id}", misura).with(comeErogatrice).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"tramiteProfessionista\": true}"))
            .andExpect(status().isNoContent());
        assertThat(rigaOfferta()).containsEntry("attiva", true).containsEntry("tramite_professionista", true);
        assertThat(riga(richiesta)).as("dopo la nuova dichiarazione").isEqualTo(approvato);

        mvc.perform(post("/api/catalogo/misure/{id}/disattivazione", misura).with(comeBanco).with(csrf()))
            .andExpect(status().isOk());
        assertThat(riga(richiesta)).as("dopo la disattivazione della misura").isEqualTo(approvato);

        mvc.perform(get("/api/richieste/{id}", richiesta).with(comeErogatrice))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.richiesta.stato").value("CONFERMATA"))
            .andExpect(jsonPath("$.accordo.luogo").value("Sede di esempio"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "update richieste set accordo_modalita = null, accordo_data_ora = null, accordo_luogo = null,"
            + " accordo_nome_referente = null, accordo_cognome_referente = null,"
            + " accordo_telefono_referente = null where id = ?",
        "update richieste set accordo_link = 'https://videochiamata.example/stanza' where id = ?",
        "update richieste set accordo_data_ora = null where id = ?"
    })
    @DisplayName("I vincoli della V14 impediscono di tenere un accordo confermato incompleto o di due modalità")
    void vincoliDiCoerenza(String sql) {
        UUID richiesta = dati.appuntamento(titolare, misura, erogatrice, Instant.parse("2030-04-02T08:00:00Z"),
            "CONFERMATA");
        Map<String, Object> approvato = riga(richiesta);

        assertThatThrownBy(() -> jdbc.update(sql, richiesta)).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(riga(richiesta)).isEqualTo(approvato);
    }

    // ------------------------------------------------------------------ appoggi

    private UUID inProgrammazione(UUID erogatore, String ambito) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario, inviata_il,
                                       stato, erogatore_id, erogatore_ambito)
                values (?, ?, ?, 'napoli', 'PERSONA', ?, 'IN_PROGRAMMAZIONE', ?, ?)
                """, id, titolare, misura, Timestamp.from(Instant.parse("2026-12-01T09:00:00Z")), erogatore, ambito);
        return id;
    }

    private ResultActions conferma(UUID richiesta, String corpo) throws Exception {
        return mvc.perform(post("/api/richieste/{id}/conferma", richiesta).with(comeBanco).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private static String inPresenza(String dataOra) {
        return """
                {"modalita": "IN_PRESENZA", "dataOra": "%s", "luogo": "Sede di prova, via Sintetica 1",
                 "nomeReferente": "Referente", "cognomeReferente": "Sintetico", "telefonoReferente": "+39 081 000 0000"}
                """.formatted(dataOra);
    }

    private Map<String, Object> riga(UUID richiesta) {
        return jdbc.queryForMap(SELEZIONE_RIGA, richiesta);
    }

    private Map<String, Object> rigaOfferta() {
        List<Map<String, Object>> righe = jdbc.queryForList(
            "select attiva, tramite_professionista from catalogo_offerte_opt where opt_id = ? and misura_id = ?",
            erogatrice, misura);
        assertThat(righe).as("una sola riga di offerta per OPT e misura").hasSize(1);
        return righe.getFirst();
    }

    /** Destinatari degli avvisi ACCORDO_CONFERMATO della pratica, una voce per riga. */
    private List<UUID> destinatariAccordoConfermato(UUID richiesta) {
        return jdbc.queryForList("""
                select destinatario_id from comunicazioni_avvisi_operativi
                where richiesta_id = ? and tipo = 'ACCORDO_CONFERMATO'
                """, UUID.class, richiesta);
    }

    private int avvisi(UUID richiesta) {
        return jdbc.queryForObject("select count(*) from comunicazioni_avvisi_operativi where richiesta_id = ?",
            Integer.class, richiesta);
    }
}
