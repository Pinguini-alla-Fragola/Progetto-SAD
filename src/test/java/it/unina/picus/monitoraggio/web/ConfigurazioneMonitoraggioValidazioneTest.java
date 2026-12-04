package it.unina.picus.monitoraggio.web;

import com.jayway.jsonpath.JsonPath;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Copre le risposte del Banco ai dati non validi su regole di rettifica, bozze e pubblicazioni. */
@IntegrazionePostgresql
class ConfigurazioneMonitoraggioValidazioneTest {

    private static final String OPT = "/api/monitoraggio/tracciati/TM-OPT-01";
    private static final String OPERATORE = "/api/monitoraggio/tracciati/TM-OP-01";
    private static final String REGOLE = "/api/monitoraggio/configurazione-opt";
    private static final String PREFISSO = "prova-val-";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private DatiSintetici dati;
    private UUID banco;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco di prova");
    }

    @AfterEach
    void ripristina() throws Exception {
        comeBanco(json(put(REGOLE), "{\"correzioniAbilitate\":false}").with(csrf()));
        jdbc.update("""
                delete from monitoraggio_configurazioni_trimestre where versione_id in
                (select id from monitoraggio_versioni_categorie where codice_versione like 'prova-val-%')
                """);
        jdbc.update("delete from monitoraggio_versioni_categorie where codice_versione like 'prova-val-%'");
        dati.svuota();
    }

    @Test
    void leRegoleDiRettificaAccettanoSoloUnBooleanoEUnaScadenzaIso() throws Exception {
        for (String corpo : List.of("{}", "{\"correzioniAbilitate\":\"si\"}")) {
            comeBanco(json(put(REGOLE), corpo).with(csrf()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.correzioniAbilitate").exists());
        }
        for (String scadenza : List.of("\"\"", "42", "\"domani\"")) {
            comeBanco(json(put(REGOLE), "{\"correzioniAbilitate\":true,\"scadenzaCorrezioni\":" + scadenza + "}")
                    .with(csrf()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.scadenzaCorrezioni").exists());
        }
        comeBanco(json(put(REGOLE),
                "{\"correzioniAbilitate\":true,\"scadenzaCorrezioni\":\" 2031-03-31T22:00:00Z \",\"versioneRecord\":"
                        + revisioneRegole() + "}").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correzioniAbilitate").value(true))
                .andExpect(jsonPath("$.scadenzaCorrezioni").exists());
        comeBanco(get(REGOLE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correzioniAbilitate").value(true))
                .andExpect(jsonPath("$.scadenzaCorrezioni").exists());
    }

    @Test
    void segnalaRigaECampoDiOgniCategoriaNonValida() throws Exception {
        String lunga = "x".repeat(1001);
        comeBanco(json(post(OPT + "/bozze"), """
                {"codiceVersione":"prova-val-voci","descrizione":"Bozza",
                 "voci":[null,
                         {"codice":"non valido!","descrizione":"Voce"},
                         {"codice":"VOCE_A","descrizione":"  "},
                         {"codice":"VOCE_B","descrizione":"Voce","definizione":"%s"},
                         {"codice":"VOCE_C","descrizione":"Voce","ordine":-1}]}
                """.formatted(lunga)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi['voci[0]']").exists())
                .andExpect(jsonPath("$.campi['voci[1].codice']").exists())
                .andExpect(jsonPath("$.campi['voci[2].descrizione']").exists())
                .andExpect(jsonPath("$.campi['voci[3].definizione']").exists())
                .andExpect(jsonPath("$.campi['voci[4].ordine']").exists());
    }

    @Test
    void rifiutaVersioniSenzaCategorieConCodiciDuplicatiOConCodiceGiaUsato() throws Exception {
        comeBanco(json(post(OPT + "/bozze"), "{\"codiceVersione\":\"prova-val-vuota\",\"descrizione\":\" \"}")
                .with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.descrizione").exists())
                .andExpect(jsonPath("$.campi.voci").exists());
        comeBanco(json(post(OPT + "/bozze"), """
                {"codiceVersione":"non valido!","descrizione":"Bozza",
                 "voci":[{"codice":"MINORI","descrizione":"Voce"},{"codice":"MINORI","descrizione":"Altra"}]}
                """).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.codiceVersione").exists())
                .andExpect(jsonPath("$.campi['voci[1].codice']").exists());

        String id = nuovaBozza(OPT, "prova-val-doppia");
        comeBanco(json(post(OPT + "/bozze"), bozza("prova-val-doppia")).with(csrf()))
                .andExpect(status().isConflict());
        comeBanco(json(put(OPT + "/bozze/" + id), "{\"versioneRecord\":-1,\"descrizione\":\"Bozza\",\"voci\":[]}")
                .with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.versioneRecord").exists());
        comeBanco(get(OPT + "/versioni"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].codiceVersione", hasItem("prova-val-doppia")));
    }

    @Test
    void indicaPercheUnaVersioneNonSiPuoPubblicare() throws Exception {
        String id = nuovaBozza(OPT, "prova-val-pubblica");
        String pubblica = OPT + "/versioni/" + id + "/pubblica";
        for (String corpo : List.of("{}", "{\"anno\":2031}", "{\"trimestre\":1}")) {
            comeBanco(json(post(pubblica), corpo).with(csrf()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.trimestre").exists());
        }
        comeBanco(json(post(pubblica), "{\"anno\":2031,\"trimestre\":5}").with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.trimestre").exists());
        comeBanco(json(post(pubblica), "{\"anno\":0,\"trimestre\":1}").with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.anno").exists());
        comeBanco(json(post(pubblica), "{\"anno\":2031,\"trimestre\":1,\"versioneRecord\":-1}").with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.versioneRecord").exists());
        comeBanco(json(post(OPERATORE + "/versioni/" + id + "/pubblica"), "{\"anno\":2031,\"trimestre\":1,\"versioneRecord\":0}")
                .with(csrf()))
                .andExpect(status().isNotFound());

        comeBanco(json(post(pubblica), "{\"anno\":2031,\"trimestre\":1,\"versioneRecord\":0}").with(csrf()))
                .andExpect(status().isOk());
        String altra = nuovaBozza(OPT, "prova-val-seconda");
        comeBanco(json(post(OPT + "/versioni/" + altra + "/pubblica"), "{\"anno\":2031,\"trimestre\":1,\"versioneRecord\":0}")
                .with(csrf()))
                .andExpect(status().isConflict());
        comeBanco(get(OPT + "/configurazioni"))
                .andExpect(status().isOk());
    }

    @Test
    void unaVersioneStoricaNonSiPubblicaEUnTracciatoSconosciutoESegnalato() throws Exception {
        UUID legacy = jdbc.queryForObject("""
                select id from monitoraggio_versioni_categorie
                where tracciato = 'TM-OPT-01' and stato = 'LEGACY' limit 1
                """, UUID.class);
        comeBanco(json(post(OPT + "/versioni/" + legacy + "/pubblica"), "{\"anno\":2031,\"trimestre\":2,\"versioneRecord\":0}")
                .with(csrf()))
                .andExpect(status().isConflict());
        comeBanco(get("/api/monitoraggio/tracciati/TM-XX-99/versioni"))
                .andExpect(status().isBadRequest());
        comeBanco(get(OPT + "/versioni/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    private String nuovaBozza(String percorso, String codice) throws Exception {
        String risposta = comeBanco(json(post(percorso + "/bozze"), bozza(codice)).with(csrf()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(risposta, "$.id");
    }

    private static String bozza(String codice) {
        return """
                {"codiceVersione":"%s","descrizione":"Bozza di prova",
                 "voci":[{"codice":"MINORI","descrizione":"Voce di prova","definizione":"Regola"}]}
                """.formatted(codice);
    }

    /** Revisione delle regole delle correzioni, letta come la legge il Banco prima di salvarle. */
    private long revisioneRegole() throws Exception {
        String json = comeBanco(get(REGOLE)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.versioneRecord")).longValue();
    }

    private ResultActions comeBanco(MockHttpServletRequestBuilder richiesta) throws Exception {
        return mvc.perform(richiesta.with(user(banco.toString()).roles("BANCO")));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder richiesta, String corpo) {
        return richiesta.contentType(MediaType.APPLICATION_JSON).content(corpo);
    }
}
