package it.unina.picus.richieste.web;

import static it.unina.picus.shared.OrariOfferta.singola;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static it.unina.picus.richieste.web.CorpiConfermaAccordo.LUOGO;
import static it.unina.picus.richieste.web.CorpiConfermaAccordo.inPresenza;
import static it.unina.picus.richieste.web.CorpiConfermaAccordo.json;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.core.NestedExceptionUtils;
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
 * A differenza dei test black box, qui si osservano le righe di PostgreSQL. I test provano che nessuna colonna delle
 * tabelle di richieste e catalogo parla ancora di fasce o ricorrenze, che la data scritta dal Banco si salva come
 * istante esatto, che il ritiro e la nuova dichiarazione dell'offerta non scrivono sulla riga della richiesta, che
 * una conferma respinta non lascia scritture parziali né avvisi, che quella accettata avvisa titolare ed erogatore,
 * e che i vincoli della V14 impediscono a PostgreSQL di tenere un accordo incoerente con lo stato o con la modalità.
 * L'aggiornamento di un database che aveva ancora le fasce (passaggio da V65 a V66) è provato a parte da
 * MigrazioneRimozioneFasceTest; l'eliminazione della tabella da RimozioneFasceTest (#443).
 *
 * La pratica In programmazione si prepara direttamente nel database, perché il flusso completo dall'invio
 * all'assegnazione è già percorso nei test black box; l'account è simulato con l'UUID del proprio utente, che
 * esiste nel database con lo stesso ruolo, e ogni comando porta il token CSRF.
 *
 * Le varianti dei campi delle fasce, la disattivazione della misura e la lettura dell'accordo dalle tre parti sono
 * provate solo da AccordoSenzaFasceBlackBoxTest: qui restano i controlli che hanno bisogno delle righe del database.
 *
 * Orologio. Il contesto usa l'orologio fisso di OrologioAccordiDiProva, fermo al 01/03/2030 alle 09:00 UTC:
 * le date degli accordi, tutte successive, restano future a qualunque data si eseguano i test.
 *
 * Esecuzione: tag task-327; richiede Docker attivo per PostgreSQL 17.
 */
@IntegrazionePostgresql
@Import(OrologioAccordiDiProva.class)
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
    @DisplayName("Dopo le migrazioni nessuna colonna di richieste e catalogo, accordo compreso, riferisce fasce, ricorrenze od occorrenze")
    void colonneSenzaFasce() {
        assertThat(jdbc.queryForList("""
                select column_name from information_schema.columns
                where table_schema = current_schema() and table_name = 'richieste'
                  and column_name like 'accordo\\_%' escape '\\'
                """, String.class)).as("colonne dell'accordo presenti").isNotEmpty();
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_schema = current_schema() and table_name = 'catalogo_offerte_opt'
                """, Integer.class)).as("colonne delle offerte presenti, il filtro non guarda tabelle inesistenti")
            .isPositive();
        assertThat(jdbc.queryForList("""
                select table_name || '.' || column_name from information_schema.columns
                where table_schema = current_schema()
                  and (table_name = 'richieste' or table_name like 'richieste\\_%' escape '\\'
                       or table_name like 'catalogo\\_%' escape '\\')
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
            .containsEntry("accordo_luogo", LUOGO)
            .containsEntry("accordo_link", null);
        assertThat(((Timestamp) riga.get("accordo_data_ora")).toInstant())
            .isEqualTo(Instant.parse("2030-03-17T05:47:12.345678Z"));
    }

    @Test
    @DisplayName("Una conferma con un campo delle fasce rimosse è respinta per intero, senza scritture né avvisi")
    void confermaRespintaSenzaScritture() throws Exception {
        UUID richiesta = inProgrammazione(erogatrice, "STESSO_COMUNE");
        Map<String, Object> prima = riga(richiesta);
        Map<String, Object> corpo = inPresenza("2030-03-17T06:47");
        corpo.put("fasciaId", 1);

        conferma(richiesta, corpo)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi.accordo").value("Usa solo i campi della conferma"))
            .andExpect(jsonPath("$.campi.length()").value(1));

        assertThat(riga(richiesta)).isEqualTo(prima);
        assertThat(avvisi(richiesta)).isZero();
    }

    @Test
    @DisplayName("La conferma accettata avvisa una volta sola la titolare e l'erogatrice")
    void confermaAccettataAvvisaLeParti() throws Exception {
        UUID richiesta = inProgrammazione(erogatrice, "STESSO_COMUNE");

        conferma(richiesta, inPresenza("2030-03-17T06:47")).andExpect(status().isOk());

        assertThat(destinatariAccordoConfermato(richiesta)).containsExactlyInAnyOrder(titolare, erogatrice);
    }

    @Test
    @Tag("task-655")
    @DisplayName("Un accordo confermato resta identico dopo il ritiro e la nuova dichiarazione dell'offerta")
    void accordoConfermatoConservato() throws Exception {
        UUID richiesta = dati.appuntamento(titolare, misura, erogatrice, Instant.parse("2030-04-02T08:00:00Z"),
            "CONFERMATA");
        Map<String, Object> approvato = riga(richiesta);

        mvc.perform(delete("/api/catalogo/offerte-opt/misure/{id}", misura).with(comeErogatrice).with(csrf()))
            .andExpect(status().isNoContent());
        assertThat(rigaOfferta()).containsEntry("attiva", false);
        assertThat(riga(richiesta)).as("dopo il ritiro").isEqualTo(approvato);

        mvc.perform(put("/api/catalogo/offerte-opt/misure/{id}", misura).with(comeErogatrice).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(singola(true)))
            .andExpect(status().isNoContent());
        assertThat(rigaOfferta()).containsEntry("attiva", true).containsEntry("tramite_professionista", true);
        assertThat(riga(richiesta)).as("dopo la nuova dichiarazione").isEqualTo(approvato);
    }

    static Stream<Arguments> violazioniDellaV14() {
        return Stream.of(
            Arguments.of("confermata senza accordo", "richieste_stato_accordo_ck",
                "update richieste set accordo_modalita = null, accordo_data_ora = null, accordo_luogo = null,"
                    + " accordo_nome_referente = null, accordo_cognome_referente = null,"
                    + " accordo_telefono_referente = null where id = ?"),
            Arguments.of("in presenza con il link della distanza", "richieste_dettagli_accordo_ck",
                "update richieste set accordo_link = 'https://videochiamata.example/stanza' where id = ?"),
            Arguments.of("in presenza senza data", "richieste_dettagli_accordo_ck",
                "update richieste set accordo_data_ora = null where id = ?"));
    }

    @ParameterizedTest(name = "{0}: respinto da {1}")
    @MethodSource("violazioniDellaV14")
    @DisplayName("I vincoli della V14 impediscono di tenere un accordo confermato incompleto o di due modalità")
    void vincoliDiCoerenza(String caso, String vincoloAtteso, String sql) {
        UUID richiesta = dati.appuntamento(titolare, misura, erogatrice, Instant.parse("2030-04-02T08:00:00Z"),
            "CONFERMATA");
        Map<String, Object> approvato = riga(richiesta);

        assertThatThrownBy(() -> jdbc.update(sql, richiesta))
            .isInstanceOf(DataIntegrityViolationException.class)
            .satisfies(errore -> {
                PSQLException causa = (PSQLException) NestedExceptionUtils.getMostSpecificCause(errore);
                assertThat(causa.getSQLState()).as("violazione di un vincolo check").isEqualTo("23514");
                assertThat(causa.getServerErrorMessage()).isNotNull();
                assertThat(causa.getServerErrorMessage().getConstraint()).as("vincolo violato")
                    .isEqualTo(vincoloAtteso);
            });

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

    private ResultActions conferma(UUID richiesta, Map<String, Object> corpo) throws Exception {
        return mvc.perform(post("/api/richieste/{id}/conferma", richiesta).with(comeBanco).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(json(corpo)));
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
