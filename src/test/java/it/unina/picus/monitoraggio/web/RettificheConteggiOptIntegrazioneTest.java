package it.unina.picus.monitoraggio.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Collaudo della rettifica dei conteggi della OPT (#418, #421) con HTTP, Spring Security e PostgreSQL: disponibilità
 * del trimestre senza le impostazioni del Banco, finestra chiusa, aperta e scaduta mentre il modulo è aperto,
 * sostituzione del valore nella consultazione della OPT e nel riepilogo del Banco, zero esplicito distinto da un dato
 * assente e isolamento tra OPT.
 *
 * <p>Due OPT e i trimestri 1 e 2 del 2026, con le voci della versione provvisoria di TM-OPT-01. Ogni caso gira in una
 * transazione annullata alla fine; le voci del registro delle operazioni, scritte fuori dalla transazione, si tolgono
 * dopo.</p>
 */
@IntegrazionePostgresql
@Transactional
@Tag("issue-421")
@DisplayName("#421 Rettifica dei conteggi della OPT: disponibilità, finestra del Banco e riepilogo")
class RettificheConteggiOptIntegrazioneTest {

    private static final String CONTEGGI = "/api/monitoraggio/conteggi-opt";
    private static final String DISPONIBILITA = CONTEGGI + "/rettifica";
    private static final String RIEPILOGO = CONTEGGI + "/riepilogo";
    private static final String REGOLE = "/api/monitoraggio/configurazione-opt";
    private static final String CHIUSA =
            "I conteggi per questa voce risultano già registrati e le correzioni sono disattivate dal Banco.";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private long m01;
    private UUID banco;
    private UUID operatore;
    private UUID optA;
    private UUID optB;

    @BeforeEach
    void prepara() {
        DatiSintetici dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        banco = dati.banco("Banco rettifiche conteggi");
        operatore = dati.operatore("Operatore rettifiche conteggi", "INTERNO_BANCO", "napoli", false, m01);
        optA = dati.opt("OPT Alfa rettifiche", "napoli");
        optB = dati.opt("OPT Beta rettifiche", "portici");
    }

    @AfterTransaction
    void togliVociDelRegistro() {
        jdbc.update("delete from registro_operazioni where account_id in (?, ?, ?, ?)", banco, operatore, optA, optB);
    }

    @Test
    @DisplayName("Per impostazione la finestra è chiusa: la OPT lo sa senza vedere le regole e il valore resta")
    void chiusaPerImpostazione() throws Exception {
        disponibilita(optA, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.trimestre.anno").value(2026))
                .andExpect(jsonPath("$.trimestre.numero").value(1))
                .andExpect(jsonPath("$.finestra.stato").value("CHIUSA"))
                .andExpect(jsonPath("$.finestra.scadenza").value(nullValue()))
                .andExpect(jsonPath("$.finestra.aperta").value(false))
                .andExpect(jsonPath("$.conInvii").value(false))
                .andExpect(jsonPath("$.ammessa").value(false))
                .andExpect(jsonPath("$.correzioniAbilitate").doesNotExist())
                .andExpect(jsonPath("$.versioneRecord").doesNotExist())
                .andExpect(jsonPath("$.finestra.versioneRecord").doesNotExist());
        registra(optA, 1, Map.of("MINORI", 4L)).andExpect(status().isNoContent());

        disponibilita(optA, 1).andExpect(jsonPath("$.conInvii").value(true))
                .andExpect(jsonPath("$.ammessa").value(false));
        registra(optA, 1, Map.of("MINORI", 7L)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value(CHIUSA));

        assertThat(consulta(optA, 1)).containsExactly(Map.entry("MINORI", 4L));
        assertThat(esitiNelRegistro(optA)).containsExactly("RIUSCITA", "CONFLITTO");
    }

    @Test
    @DisplayName("Con la finestra aperta la correzione sostituisce il valore una volta; lo zero resta distinto dall'assenza")
    void correzioneSostituisceIlValore() throws Exception {
        registra(optA, 1, Map.of("MINORI", 4L, "ANZIANI", 0L)).andExpect(status().isNoContent());
        registra(optB, 1, Map.of("MINORI", 3L)).andExpect(status().isNoContent());
        apri(null);

        disponibilita(optA, 1).andExpect(jsonPath("$.finestra.stato").value("APERTA"))
                .andExpect(jsonPath("$.finestra.aperta").value(true))
                .andExpect(jsonPath("$.ammessa").value(true));
        disponibilita(optA, 2).andExpect(jsonPath("$.finestra.aperta").value(true))
                .andExpect(jsonPath("$.conInvii").value(false))
                .andExpect(jsonPath("$.ammessa").value(false));
        registra(optA, 1, Map.of("MINORI", 7L, "ANZIANI", 0L)).andExpect(status().isNoContent());

        assertThat(consulta(optA, 1)).containsOnly(Map.entry("MINORI", 7L), Map.entry("ANZIANI", 0L));
        come(banco, get(RIEPILOGO).param("anno", "2026").param("trimestre", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.righe.length()").value(3))
                .andExpect(jsonPath(totale("MINORI")).value(contains(10)))
                .andExpect(jsonPath(totale("ANZIANI")).value(contains(0)))
                .andExpect(jsonPath(totale("NUCLEI_FAMILIARI")).isEmpty())
                .andExpect(jsonPath(totale("PERSONE_RAGGIUNTE")).isEmpty());
        assertThat(jdbc.queryForObject("select count(*) from monitoraggio_conteggi_opt where opt_id = ?",
                Integer.class, optA)).as("la correzione non aggiunge righe").isEqualTo(2);
        assertThat(esitiNelRegistro(optA)).containsExactly("RIUSCITA", "RIUSCITA");
    }

    @Test
    @DisplayName("Una scadenza passata mentre il modulo è aperto rifiuta la correzione con il suo messaggio")
    void scadutaDuranteLaCompilazione() throws Exception {
        registra(optA, 1, Map.of("MINORI", 4L)).andExpect(status().isNoContent());
        apri("2030-01-01T10:00");
        disponibilita(optA, 1).andExpect(jsonPath("$.finestra.stato").value("APERTA"))
                .andExpect(jsonPath("$.finestra.scadenza").value("2030-01-01T09:00:00Z"))
                .andExpect(jsonPath("$.ammessa").value(true));

        come(banco, json(put(REGOLE), regole(true, "\"2020-01-01T10:00\"", revisione())))
                .andExpect(status().isOk());

        disponibilita(optA, 1).andExpect(jsonPath("$.finestra.stato").value("SCADUTA"))
                .andExpect(jsonPath("$.finestra.scadenza").value("2020-01-01T09:00:00Z"))
                .andExpect(jsonPath("$.finestra.aperta").value(false))
                .andExpect(jsonPath("$.ammessa").value(false));
        registra(optA, 1, Map.of("MINORI", 7L)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value(
                        "Il termine fissato dal Banco per le correzioni dei conteggi è scaduto."));
        assertThat(consulta(optA, 1)).containsExactly(Map.entry("MINORI", 4L));
    }

    @Test
    @DisplayName("La disponibilità è solo della OPT e chiede un trimestre valido")
    void accessoEPeriodo() throws Exception {
        for (UUID altro : List.of(banco, operatore)) {
            disponibilita(altro, 1).andExpect(status().isForbidden());
        }
        mvc.perform(get(DISPONIBILITA).param("anno", "2026").param("trimestre", "1"))
                .andExpect(status().isUnauthorized());
        come(optA, get(DISPONIBILITA).param("trimestre", "1")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.anno").exists());
        come(optA, get(DISPONIBILITA).param("anno", "2026").param("trimestre", "5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.trimestre").exists());
    }

    @Test
    @DisplayName("Ogni OPT vede e corregge solo i propri invii: il primo invio di un'altra non è una correzione")
    void isolamentoTraOpt() throws Exception {
        registra(optA, 1, Map.of("MINORI", 4L)).andExpect(status().isNoContent());

        disponibilita(optB, 1).andExpect(jsonPath("$.conInvii").value(false));
        registra(optB, 1, Map.of("MINORI", 9L)).andExpect(status().isNoContent());
        disponibilita(optB, 1).andExpect(jsonPath("$.conInvii").value(true))
                .andExpect(jsonPath("$.ammessa").value(false));

        assertThat(consulta(optA, 1)).containsExactly(Map.entry("MINORI", 4L));
        assertThat(consulta(optB, 1)).containsExactly(Map.entry("MINORI", 9L));
    }

    private ResultActions disponibilita(UUID attore, int trimestre) throws Exception {
        return come(attore, get(DISPONIBILITA).param("anno", "2026").param("trimestre", String.valueOf(trimestre)));
    }

    private ResultActions registra(UUID attore, int trimestre, Map<String, Long> voci) throws Exception {
        StringBuilder elenco = new StringBuilder();
        new TreeMap<>(voci).forEach((voce, valore) -> elenco.append(elenco.isEmpty() ? "" : ",")
                .append("{\"misuraId\":%d,\"voce\":\"%s\",\"valore\":%d}".formatted(m01, voce, valore)));
        return come(attore, json(post(CONTEGGI),
                "{\"anno\":2026,\"trimestre\":%d,\"voci\":[%s]}".formatted(trimestre, elenco)));
    }

    /** Conteggi della OPT nel trimestre, letti dalla sua consultazione. */
    private Map<String, Long> consulta(UUID attore, int trimestre) throws Exception {
        String risposta = come(attore, get(CONTEGGI).param("optId", attore.toString()).param("anno", "2026")
                .param("trimestre", String.valueOf(trimestre))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> righe = JsonPath.read(risposta, "$[*].conteggio");
        Map<String, Long> valori = new TreeMap<>();
        righe.forEach(riga -> valori.put((String) riga.get("voce"), ((Number) riga.get("valore")).longValue()));
        return valori;
    }

    private String totale(String voce) {
        return "$.totali[?(@.misuraId == %d && @.voce == '%s')].valore".formatted(m01, voce);
    }

    /** Il Banco apre le correzioni dei conteggi, con la scadenza in ora di Roma se indicata. */
    private void apri(String scadenza) throws Exception {
        come(banco, json(put(REGOLE), regole(true, scadenza == null ? "null" : "\"" + scadenza + "\"", revisione())))
                .andExpect(status().isOk());
    }

    private long revisione() {
        return jdbc.queryForObject("select versione_record from monitoraggio_configurazione", Long.class);
    }

    private static String regole(boolean abilitate, String scadenza, long revisione) {
        return "{\"correzioniAbilitate\":%s,\"scadenzaCorrezioni\":%s,\"versioneRecord\":%d}"
                .formatted(abilitate, scadenza, revisione);
    }

    private List<String> esitiNelRegistro(UUID opt) {
        return jdbc.queryForList("""
                select esito from registro_operazioni where operazione = 'CONTEGGI_INVIO' and account_id = ?
                order by id
                """, String.class, opt);
    }

    private ResultActions come(UUID attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        String ruolo = attore.equals(banco) ? "BANCO" : attore.equals(operatore) ? "OPERATORE" : "OPT";
        return mvc.perform(richiesta.with(user(attore.toString()).roles(ruolo)).with(csrf()));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder richiesta, String corpo) {
        return richiesta.contentType(MediaType.APPLICATION_JSON).content(corpo);
    }
}
