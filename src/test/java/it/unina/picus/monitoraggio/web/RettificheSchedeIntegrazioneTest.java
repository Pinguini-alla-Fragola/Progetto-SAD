package it.unina.picus.monitoraggio.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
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
 * Collaudo della rettifica delle schede degli operatori (#414, #417) con HTTP, Spring Security e PostgreSQL: finestra
 * chiusa per impostazione, aperta e scaduta, rettifica riservata al titolare, versione di partenza, categorie del
 * trimestre della scheda, dati conservati dopo un rifiuto e sostituzione dei valori nel riepilogo del Banco.
 *
 * <p>Due trimestri con categorie pubblicate diverse (2026: il primo con MINORI e ANZIANI, il secondo con soli MINORI)
 * e due operatori. Ogni caso gira in una transazione annullata alla fine; le voci del registro delle operazioni, scritte
 * fuori dalla transazione, si tolgono dopo.</p>
 */
@IntegrazionePostgresql
@Transactional
@Tag("issue-417")
@DisplayName("#417 Rettifica della scheda dell'Operatore: finestra del Banco, titolare e riepilogo")
class RettificheSchedeIntegrazioneTest {

    private static final String SCHEDE = "/api/monitoraggio/schede-operatore";
    private static final String DISPONIBILITA = SCHEDE + "/rettifica";
    private static final String REGOLE = "/api/monitoraggio/configurazione-schede";
    private static final String TRACCIATO = "/api/monitoraggio/tracciati/TM-OP-01";
    private static final String CHIUSA = "Il Banco ha chiuso le rettifiche delle schede: la scheda inviata resta com'era.";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID banco;
    private UUID operatore;
    private UUID collega;
    private UUID opt;

    @BeforeEach
    void prepara() throws Exception {
        DatiSintetici dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco rettifiche");
        operatore = dati.operatore("Operatore rettifiche", "INTERNO_BANCO", "napoli", false);
        collega = dati.operatore("Collega rettifiche", "ESTERNO_PAGATO_BANCO", "napoli", false);
        opt = dati.opt("OPT rettifiche", "napoli");
        pubblica("prova-417-primo", 1, "MINORI", "ANZIANI");
        pubblica("prova-417-secondo", 2, "MINORI");
    }

    @AfterTransaction
    void togliVociDelRegistro() {
        jdbc.update("delete from registro_operazioni where account_id in (?, ?, ?)", banco, operatore, collega);
    }

    @Test
    @DisplayName("Per impostazione la finestra è chiusa: la rettifica è rifiutata e la scheda resta com'era")
    void chiusaPerImpostazione() throws Exception {
        UUID scheda = invia(operatore, 1, "{\"MINORI\":4}");

        come(operatore, get(DISPONIBILITA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("CHIUSA"))
                .andExpect(jsonPath("$.scadenza").value(nullValue()))
                .andExpect(jsonPath("$.aperta").value(false))
                .andExpect(jsonPath("$.versioneRecord").doesNotExist());
        rettifica(operatore, scheda, 1, "{\"MINORI\":7}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value(CHIUSA));

        assertThat(conteggi(scheda)).containsExactly(Map.entry("MINORI", 4L));
        assertThat(versione(scheda)).isEqualTo(1);
        assertThat(esitoNelRegistro(scheda)).isEqualTo("CONFLITTO");
    }

    @Test
    @DisplayName("Con la finestra aperta il titolare rettifica: nuova versione e un solo valore nel riepilogo")
    void rettificaAccettata() throws Exception {
        UUID scheda = invia(operatore, 1, "{\"MINORI\":4,\"ANZIANI\":2}");
        invia(collega, 1, "{\"MINORI\":3}");
        apri(null);

        come(operatore, get(DISPONIBILITA)).andExpect(jsonPath("$.stato").value("APERTA"))
                .andExpect(jsonPath("$.aperta").value(true));
        rettifica(operatore, scheda, 1, "{\"MINORI\":7}").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(scheda.toString()))
                .andExpect(jsonPath("$.versione.numero").value(2))
                .andExpect(jsonPath("$.versione.rettificataIl").value(notNullValue()));

        come(operatore, get(SCHEDE + "/" + scheda)).andExpect(status().isOk())
                .andExpect(jsonPath("$.versione.numero").value(2))
                .andExpect(jsonPath("$.dati.ore").value(8))
                .andExpect(jsonPath("$.dati.qualifica").value("Educatrice"))
                .andExpect(jsonPath("$.dati.conteggi.MINORI").value(7))
                .andExpect(jsonPath("$.dati.conteggi.ANZIANI").doesNotExist())
                .andExpect(jsonPath("$.sintesi.inviataIl").value(notNullValue()));
        come(banco, get(SCHEDE + "/ricevute/riepilogo?anno=2026&trimestre=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.numeroSchede").value(2))
                .andExpect(jsonPath("$.conteggi.MINORI").value("10"))
                .andExpect(jsonPath("$.conteggi.ANZIANI").doesNotExist());
        assertThat(jdbc.queryForObject("select count(*) from monitoraggio_schede_operatore where operatore_id = ?",
                Integer.class, operatore)).as("la rettifica non crea una seconda scheda").isEqualTo(1);
        assertThat(esitoNelRegistro(scheda)).isEqualTo("RIUSCITA");
    }

    @Test
    @DisplayName("Le regole delle schede sono del Banco, con revisione, e non toccano quelle dei conteggi OPT")
    void regoleDelBanco() throws Exception {
        come(banco, get(REGOLE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.correzioniAbilitate").value(false))
                .andExpect(jsonPath("$.scadenzaCorrezioni").value(nullValue()))
                .andExpect(jsonPath("$.versioneRecord").value(0));
        long revisioneConteggi = revisioneConteggiOpt();

        come(banco, json(put(REGOLE), regole(true, "\"2030-06-15T12:30\"", 0))).andExpect(status().isOk())
                .andExpect(jsonPath("$.correzioniAbilitate").value(true))
                .andExpect(jsonPath("$.scadenzaCorrezioni").value("2030-06-15T10:30:00Z"))
                .andExpect(jsonPath("$.versioneRecord").value(1));
        come(banco, json(put(REGOLE), regole(false, "null", 0))).andExpect(status().isConflict());
        come(banco, json(put(REGOLE), "{\"correzioniAbilitate\":true}")).andExpect(status().isConflict());
        come(banco, json(put(REGOLE), "{\"scadenzaCorrezioni\":null,\"versioneRecord\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.correzioniAbilitate").exists());
        come(banco, json(put(REGOLE), regole(true, "\"domani\"", 1))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.scadenzaCorrezioni").exists());

        come(banco, get("/api/monitoraggio/configurazione-opt"))
                .andExpect(jsonPath("$.correzioniAbilitate").value(false))
                .andExpect(jsonPath("$.versioneRecord").value(revisioneConteggi));
        for (UUID altro : new UUID[] {operatore, opt}) {
            come(altro, get(REGOLE)).andExpect(status().isForbidden());
            come(altro, json(put(REGOLE), regole(true, "null", 1))).andExpect(status().isForbidden());
        }
        mvc.perform(get(REGOLE)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select correzioni_abilitate from monitoraggio_rettifiche_schede",
                Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("""
                select count(*) from registro_operazioni
                where operazione = 'RETTIFICHE_SCHEDE_REGOLE' and account_id = ? and esito = 'RIUSCITA'
                """, Integer.class, banco)).isEqualTo(1);
    }

    @Test
    @DisplayName("Solo il titolare rettifica: collega, Banco e OPT sono respinti e una scheda assente non si distingue")
    void soloIlTitolare() throws Exception {
        UUID scheda = invia(operatore, 1, "{\"MINORI\":4}");
        apri(null);

        String altrui = rettifica(collega, scheda, 1, "{\"MINORI\":9}").andExpect(status().isForbidden())
                .andReturn().getResponse().getContentAsString();
        String assente = rettifica(collega, UUID.randomUUID(), 1, "{\"MINORI\":9}")
                .andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();
        assertThat(assente).isEqualTo(altrui);
        rettifica(banco, scheda, 1, "{\"MINORI\":9}").andExpect(status().isForbidden());
        rettifica(opt, scheda, 1, "{\"MINORI\":9}").andExpect(status().isForbidden());
        mvc.perform(json(put(SCHEDE + "/" + scheda).param("versione", "1"), corpo("{\"MINORI\":9}")).with(csrf()))
                .andExpect(status().isUnauthorized());
        for (UUID altro : new UUID[] {banco, opt}) {
            come(altro, get(DISPONIBILITA)).andExpect(status().isForbidden());
        }

        assertThat(conteggi(scheda)).containsExactly(Map.entry("MINORI", 4L));
    }

    @Test
    @DisplayName("Una rettifica parte da una versione: se nel frattempo ne è entrata un'altra è un conflitto")
    void versioneDiPartenza() throws Exception {
        UUID scheda = invia(operatore, 1, "{\"MINORI\":4}");
        apri(null);

        rettifica(operatore, scheda, 1, "{\"MINORI\":5}").andExpect(status().isOk());
        rettifica(operatore, scheda, 1, "{\"MINORI\":6}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value(
                        "La scheda è stata rettificata dopo che l'hai aperta: riaprila per vedere i dati in vigore."));
        rettifica(operatore, scheda, 2, "{\"MINORI\":6}").andExpect(status().isOk())
                .andExpect(jsonPath("$.versione.numero").value(3));
        come(operatore, json(put(SCHEDE + "/" + scheda), corpo("{\"MINORI\":1}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.versione").exists());
        come(operatore, json(put(SCHEDE + "/" + scheda).param("versione", "uno"), corpo("{\"MINORI\":1}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.versione").exists());

        assertThat(conteggi(scheda)).containsExactly(Map.entry("MINORI", 6L));
        assertThat(versione(scheda)).isEqualTo(3);
    }

    @Test
    @DisplayName("Una scadenza passata, anche mentre il modulo è aperto, rifiuta la rettifica con un messaggio chiaro")
    void scadutaDuranteLaCompilazione() throws Exception {
        UUID scheda = invia(operatore, 1, "{\"MINORI\":4}");
        apri(null);
        come(operatore, get(DISPONIBILITA)).andExpect(jsonPath("$.aperta").value(true));

        come(banco, json(put(REGOLE), regole(true, "\"2020-01-01T10:00\"", 1))).andExpect(status().isOk());

        come(operatore, get(DISPONIBILITA)).andExpect(jsonPath("$.stato").value("SCADUTA"))
                .andExpect(jsonPath("$.scadenza").value("2020-01-01T09:00:00Z"))
                .andExpect(jsonPath("$.aperta").value(false));
        rettifica(operatore, scheda, 1, "{\"MINORI\":7}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value("Il termine fissato dal Banco per rettificare le schede è "
                        + "scaduto: la scheda inviata resta com'era."));

        come(banco, json(put(REGOLE), regole(false, "null", 2))).andExpect(status().isOk());
        rettifica(operatore, scheda, 1, "{\"MINORI\":7}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value(CHIUSA));
        assertThat(conteggi(scheda)).containsExactly(Map.entry("MINORI", 4L));
    }

    @Test
    @DisplayName("La rettifica applica tracciato e categorie del trimestre della scheda; un rifiuto non cambia nulla")
    void regoleDelTrimestre() throws Exception {
        UUID primo = invia(operatore, 1, "{\"MINORI\":4}");
        UUID secondo = invia(operatore, 2, "{\"MINORI\":2}");
        apri(null);

        rettifica(operatore, secondo, 1, "{\"ANZIANI\":1}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.conteggi").exists());
        come(operatore, json(put(SCHEDE + "/" + secondo).param("versione", "1"),
                "{\"ore\":-1,\"costoOrarioLordo\":10,\"conteggi\":{\"MINORI\":1}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.ore").exists());
        come(operatore, json(put(SCHEDE + "/" + secondo).param("versione", "1"),
                "{\"ore\":1,\"costoOrarioLordo\":10,\"conteggi\":{\"MINORI\":1},\"extra\":1}"))
                .andExpect(status().isBadRequest());
        assertThat(conteggi(secondo)).containsExactly(Map.entry("MINORI", 2L));
        assertThat(versione(secondo)).isEqualTo(1);

        rettifica(operatore, primo, 1, "{\"MINORI\":4,\"ANZIANI\":5}").andExpect(status().isOk());
        assertThat(conteggi(primo)).containsOnly(Map.entry("MINORI", 4L), Map.entry("ANZIANI", 5L));
        assertThat(jdbc.queryForObject("""
                select v.codice_versione from monitoraggio_schede_operatore s
                join monitoraggio_versioni_categorie v on v.id = s.versione_categorie_id where s.id = ?
                """, String.class, primo)).isEqualTo("prova-417-primo");
    }

    /** Pubblica per il trimestre del 2026 una versione TM-OP-01 con le voci indicate. */
    private void pubblica(String codice, int trimestre, String... voci) throws Exception {
        StringBuilder elenco = new StringBuilder();
        for (String voce : voci) {
            if (!elenco.isEmpty()) {
                elenco.append(',');
            }
            elenco.append("{\"codice\":\"%s\",\"descrizione\":\"%s\",\"definizione\":\"Regola\"}".formatted(voce, voce));
        }
        String bozza = come(banco, json(post(TRACCIATO + "/bozze"), """
                {"codiceVersione":"%s","descrizione":"Categorie di prova","voci":[%s]}
                """.formatted(codice, elenco))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        come(banco, json(post(TRACCIATO + "/versioni/" + JsonPath.read(bozza, "$.id") + "/pubblica"),
                "{\"anno\":2026,\"trimestre\":%d,\"versioneRecord\":0}".formatted(trimestre)))
                .andExpect(status().isOk());
    }

    /** Il Banco apre le rettifiche delle schede dalla revisione iniziale. */
    private void apri(String scadenza) throws Exception {
        come(banco, json(put(REGOLE), regole(true, scadenza == null ? "null" : "\"" + scadenza + "\"", 0)))
                .andExpect(status().isOk());
    }

    private UUID invia(UUID titolare, int trimestre, String conteggi) throws Exception {
        String posizione = come(titolare, json(post(SCHEDE).param("anno", "2026")
                .param("trimestre", String.valueOf(trimestre)), corpo(conteggi)))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        return UUID.fromString(posizione.substring(posizione.lastIndexOf('/') + 1));
    }

    private ResultActions rettifica(UUID attore, UUID scheda, int versione, String conteggi) throws Exception {
        String rettificati = """
                {"qualifica":"Educatrice","ore":8,"costoOrarioLordo":21.5,"conteggi":%s}
                """.formatted(conteggi);
        return come(attore, json(put(SCHEDE + "/" + scheda).param("versione", String.valueOf(versione)), rettificati));
    }

    private static String corpo(String conteggi) {
        return "{\"nome\":\"Nome\",\"ore\":12.5,\"costoOrarioLordo\":20,\"conteggi\":%s}".formatted(conteggi);
    }

    private static String regole(boolean abilitate, String scadenza, long revisione) {
        return "{\"correzioniAbilitate\":%s,\"scadenzaCorrezioni\":%s,\"versioneRecord\":%d}"
                .formatted(abilitate, scadenza, revisione);
    }

    private Map<String, Long> conteggi(UUID scheda) {
        Map<String, Long> valori = new java.util.TreeMap<>();
        jdbc.query("select categoria, valore from monitoraggio_conteggi_scheda where scheda_id = ?",
                riga -> { valori.put(riga.getString(1), riga.getLong(2)); }, scheda);
        return valori;
    }

    private int versione(UUID scheda) {
        return jdbc.queryForObject("select numero_versione from monitoraggio_schede_operatore where id = ?",
                Integer.class, scheda);
    }

    private long revisioneConteggiOpt() {
        return jdbc.queryForObject("select versione_record from monitoraggio_configurazione", Long.class);
    }

    private String esitoNelRegistro(UUID scheda) {
        return jdbc.queryForObject("""
                select esito from registro_operazioni where operazione = 'SCHEDA_RETTIFICA' and risorsa = ?
                order by id desc limit 1
                """, String.class, scheda.toString());
    }

    private ResultActions come(UUID attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        String ruolo = attore.equals(banco) ? "BANCO" : attore.equals(opt) ? "OPT" : "OPERATORE";
        return mvc.perform(richiesta.with(user(attore.toString()).roles(ruolo)).with(csrf()));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder richiesta, String corpo) {
        return richiesta.contentType(MediaType.APPLICATION_JSON).content(corpo);
    }
}
