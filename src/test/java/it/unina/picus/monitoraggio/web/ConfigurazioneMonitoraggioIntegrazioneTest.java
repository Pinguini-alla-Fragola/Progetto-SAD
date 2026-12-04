package it.unina.picus.monitoraggio.web;

import com.jayway.jsonpath.JsonPath;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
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

import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrazionePostgresql
class ConfigurazioneMonitoraggioIntegrazioneTest {

    private static final String OPT = "/api/monitoraggio/tracciati/TM-OPT-01";
    private static final String OPERATORE = "/api/monitoraggio/tracciati/TM-OP-01";
    private static final String REGOLE = "/api/monitoraggio/configurazione-opt";
    private static final String CONTEGGI = "/api/monitoraggio/conteggi-opt";
    private static final String SCHEDE = "/api/monitoraggio/schede-operatore";
    private static final String SCHEDA_VALIDA = """
            {"nome":"Nome sintetico","cognome":"Cognome sintetico","qualifica":"Educatore",
             "ore":12.5,"costoOrarioLordo":20,"conteggi":{"MINORI":9}}
            """;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private DatiSintetici dati;
    private UUID banco;
    private UUID opt;
    private UUID operatore;
    private long misura;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco di prova");
        opt = dati.opt("OPT di prova", "napoli");
        misura = dati.misura("M01");
        operatore = dati.operatore("Operatore di prova", "INTERNO_BANCO", "napoli", false, misura);
    }

    @AfterEach
    void ripristina() {
        jdbc.update("""
                delete from monitoraggio_conteggi_scheda where scheda_id in
                (select id from monitoraggio_schede_operatore where operatore_id = ?)
                """, operatore);
        jdbc.update("delete from monitoraggio_schede_operatore where operatore_id = ?", operatore);
        jdbc.update("""
                delete from monitoraggio_configurazioni_trimestre where versione_id in
                (select id from monitoraggio_versioni_categorie where codice_versione like 'prova-246-%')
                """);
        jdbc.update("delete from monitoraggio_versioni_categorie where codice_versione like 'prova-246-%'");
        dati.svuota();
    }

    @Test
    void renderizzaCategorieERettificheNelleImpostazioniDelBanco() throws Exception {
        comeBanco(get("/banco/dashboard"))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("aria-controls=\"impostazioni-categorie\""),
                        containsString("aria-controls=\"impostazioni-rettifiche\""),
                        containsString("id=\"bozza-tm-opt\""),
                        containsString("id=\"config-correzioni-opt\""),
                        not(containsString("monitoraggio-tab-config-opt")))));
    }

    @Test
    void rileggeLaBozzaEImpedisceDiSovrascrivereUnaRevisioneSuperata() throws Exception {
        String id = nuovaBozza(OPT, "prova-246-revisione");
        String dettaglio = OPT + "/versioni/" + id;
        String modifica = OPT + "/bozze/" + id;
        comeBanco(get(dettaglio))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versioneRecord").value(0));
        comeBanco(get(OPERATORE + "/versioni/" + id)).andExpect(status().isNotFound());

        String nuovaBozza = """
                {"versioneRecord":0,"descrizione":"Bozza di prova",
                 "voci":[{"codice":"MINORI","descrizione":"Etichetta aggiornata","definizione":"Regola"}]}
                """;
        comeBanco(json(put(modifica), nuovaBozza).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versioneRecord").value(greaterThan(0)));
        comeBanco(json(put(modifica), nuovaBozza.replace("aggiornata", "precedente")).with(csrf()))
                .andExpect(status().isConflict());
        comeBanco(get(dettaglio))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.voci[0].descrizione").value("Etichetta aggiornata"));

        comeBanco(json(put(modifica), nuovaBozza.replace("\"versioneRecord\":0,", "")).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.versioneRecord").exists());
    }

    @Test
    void pubblicareLeCategorieOperatoreAttivaIlVincoloSoloSulProprioTracciato() throws Exception {
        comeOperatore(json(post(SCHEDE + "?anno=2024&trimestre=1"), SCHEDA_VALIDA).with(csrf()))
                .andExpect(status().isCreated());
        String id = nuovaBozza(OPERATORE, "prova-246-operatore");
        comeBanco(json(post(OPERATORE + "/versioni/" + id + "/pubblica"),
                "{\"anno\":2024,\"trimestre\":2,\"versioneRecord\":0}").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("PUBBLICATA"));
        comeOperatore(get(SCHEDE + "/modulo?anno=2024&trimestre=1")).andExpect(status().isConflict());
        comeOperatore(json(post(SCHEDE + "?anno=2024&trimestre=1"), SCHEDA_VALIDA).with(csrf()))
                .andExpect(status().isConflict());
        comeBanco(get(SCHEDE + "/ricevute/riepilogo?anno=2024&trimestre=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conteggi").value(aMapWithSize(0)));
        comeOperatore(get(SCHEDE + "/modulo?anno=2024&trimestre=2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configurazioneCategorie.categorie[0].codice").value("MINORI"));
        comeOperatore(json(post(SCHEDE + "?anno=2024&trimestre=2"), SCHEDA_VALIDA).with(csrf()))
                .andExpect(status().isCreated());
        comeOpt(get("/api/monitoraggio/categorie?anno=2024&trimestre=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].codice").exists());

        comeBanco(get(OPERATORE + "/configurazioni"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assegnazioni[0].periodo.numero").value(2))
                .andExpect(jsonPath("$.assegnazioni[0].stato").value("PUBBLICATA"))
                .andExpect(jsonPath("$.periodiConInvii[0].numero").value(1))
                .andExpect(jsonPath("$.periodiConInvii[1].numero").value(2));
        comeBanco(get(OPT + "/configurazioni"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assegnazioni").isEmpty())
                .andExpect(jsonPath("$.periodiConInvii").isEmpty());
        comeOpt(get(OPT + "/configurazioni")).andExpect(status().isForbidden());

        comeBanco(json(put(OPERATORE + "/bozze/" + id),
                """
                {"versioneRecord":1,"descrizione":"Immutabile",
                 "voci":[{"codice":"MINORI","descrizione":"Minori","definizione":"Regola"}]}
                """).with(csrf())).andExpect(status().isConflict());
    }

    @Test
    void primaDellaPrimaPubblicazioneLOperatoreDichiaraIConteggiProvvisoriAncheAZero() throws Exception {
        comeOperatore(get(SCHEDE + "/modulo?anno=2024&trimestre=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configurazioneCategorie.codiceVersione").value("0.1"))
                .andExpect(jsonPath("$.configurazioneCategorie.stato").value("LEGACY"))
                .andExpect(jsonPath("$.configurazioneCategorie.categorie[*].codice")
                        .value(contains("ANZIANI", "MINORI", "NUCLEI_FAMILIARI", "PERSONE_RAGGIUNTE")))
                .andExpect(jsonPath("$.configurazioneCategorie.categorie[*].ordine").value(contains(0, 1, 2, 3)))
                .andExpect(jsonPath("$.configurazioneCategorie.categorie[1].descrizione").value("Minori raggiunti"))
                .andExpect(jsonPath("$.configurazioneCategorie.categorie[1].definizione")
                        .value("Categoria provvisoria del tracciato v0.1."));
        comeOperatore(json(post(SCHEDE + "?anno=2024&trimestre=1"),
                SCHEDA_VALIDA.replace("\"MINORI\":9", "\"MINORI\":0")).with(csrf()))
                .andExpect(status().isCreated());
        comeBanco(get(SCHEDE + "/ricevute/riepilogo?anno=2024&trimestre=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conteggi.MINORI").value("0"));

        String id = nuovaBozza(OPERATORE, "prova-246-regime");
        comeBanco(json(post(OPERATORE + "/versioni/" + id + "/pubblica"),
                "{\"anno\":2024,\"trimestre\":2,\"versioneRecord\":0}").with(csrf())).andExpect(status().isOk());
        comeOperatore(get(SCHEDE + "/modulo?anno=2024&trimestre=3")).andExpect(status().isConflict());
    }

    @Test
    void ilTrimestreStoricoSenzaVociOffreLeCategorieProvvisorieAncheDopoLaPrimaPubblicazione() throws Exception {
        jdbc.update("""
                insert into monitoraggio_configurazioni_trimestre (tracciato, anno, trimestre, versione_id, assegnata_il)
                values ('TM-OP-01', 2023, 4, cast('00000000-0000-0000-0000-000000000001' as uuid), now())
                """);
        try {
            comeOperatore(get(SCHEDE + "/modulo?anno=2023&trimestre=4"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.configurazioneCategorie.categorie[?(@.codice == 'MINORI')]").exists());

            String id = nuovaBozza(OPERATORE, "prova-246-storico");
            comeBanco(json(post(OPERATORE + "/versioni/" + id + "/pubblica"),
                    "{\"anno\":2024,\"trimestre\":2,\"versioneRecord\":0}").with(csrf())).andExpect(status().isOk());

            comeOperatore(get(SCHEDE + "/modulo?anno=2023&trimestre=4"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.configurazioneCategorie.categorie[?(@.codice == 'MINORI')]").exists());
            comeOperatore(json(post(SCHEDE + "?anno=2023&trimestre=4"), SCHEDA_VALIDA).with(csrf()))
                    .andExpect(status().isCreated());
            comeOperatore(get(SCHEDE + "/modulo?anno=2023&trimestre=3")).andExpect(status().isConflict());
        } finally {
            jdbc.update("""
                    delete from monitoraggio_conteggi_scheda where scheda_id in
                    (select id from monitoraggio_schede_operatore where anno = 2023 and trimestre = 4)
                    """);
            jdbc.update("delete from monitoraggio_schede_operatore where anno = 2023 and trimestre = 4");
            jdbc.update("""
                    delete from monitoraggio_configurazioni_trimestre
                    where tracciato = 'TM-OP-01' and anno = 2023 and trimestre = 4
                    """);
        }
    }

    @Test
    void laPubblicazioneOperatoreNonPuoEscludereCategorieGiaDichiarateNelTrimestre() throws Exception {
        comeOperatore(json(post(SCHEDE + "?anno=2024&trimestre=1"), SCHEDA_VALIDA).with(csrf()))
                .andExpect(status().isCreated());
        String senzaMinori = nuovaBozza(OPERATORE, "prova-246-senza-minori", "FAMIGLIE");

        comeBanco(json(post(OPERATORE + "/versioni/" + senzaMinori + "/pubblica"),
                "{\"anno\":2024,\"trimestre\":1,\"versioneRecord\":0}").with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value(containsString("MINORI")));
        comeBanco(get(OPERATORE + "/configurazioni"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assegnazioni").isEmpty());
        comeBanco(get(SCHEDE + "/ricevute/riepilogo?anno=2024&trimestre=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conteggi.MINORI").value("9"));

        String conMinori = nuovaBozza(OPERATORE, "prova-246-con-minori", "MINORI");
        comeBanco(json(post(OPERATORE + "/versioni/" + conMinori + "/pubblica"),
                "{\"anno\":2024,\"trimestre\":1,\"versioneRecord\":0}").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("PUBBLICATA"));
        comeBanco(get(SCHEDE + "/ricevute/riepilogo?anno=2024&trimestre=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conteggi.MINORI").value("9"));
    }

    @Test
    void generaICodiciEControllaLaRevisioneMostrataPrimaDiPubblicare() throws Exception {
        String risposta = comeBanco(json(post(OPT + "/bozze"), """
                {"descrizione":"Categorie per il trimestre",
                 "voci":[{"descrizione":"Giovani già accolti","definizione":"Regola"}]}
                """).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.codiceVersione").value(startsWith("v-")))
                .andExpect(jsonPath("$.voci[0].codice").value(startsWith("GIOVANI_GIA_ACCOLTI_")))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(risposta, "$.id");
        try {
            String pubblica = OPT + "/versioni/" + id + "/pubblica";
            comeBanco(json(post(pubblica), "{\"anno\":2024,\"trimestre\":2,\"versioneRecord\":1}").with(csrf()))
                    .andExpect(status().isConflict());
            comeBanco(json(post(pubblica), "{\"anno\":2024,\"trimestre\":2,\"versioneRecord\":0}").with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.stato").value("PUBBLICATA"));
        } finally {
            UUID versione = UUID.fromString(id);
            jdbc.update("delete from monitoraggio_configurazioni_trimestre where versione_id = ?", versione);
            jdbc.update("delete from monitoraggio_versioni_categorie where id = ?", versione);
        }
    }

    @Test
    void soloIlBancoConfiguraCorrezioniEIlValoreSostituisceIlPrecedente() throws Exception {
        comeBanco(get(REGOLE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.correzioniAbilitate").value(false));
        comeOpt(json(post(OPT + "/bozze"), "{").with(csrf())).andExpect(status().isForbidden());
        comeBanco(json(put(REGOLE), "{\"correzioniAbilitate\":true}")).andExpect(status().isForbidden());
        comeOpt(json(put(REGOLE), "{").with(csrf())).andExpect(status().isForbidden());

        comeOpt(json(post(CONTEGGI), conteggio(9)).with(csrf())).andExpect(status().isNoContent());
        comeOpt(json(post(CONTEGGI), conteggio(12)).with(csrf())).andExpect(status().isConflict());
        comeBanco(json(put(REGOLE), "{\"correzioniAbilitate\":true,\"versioneRecord\":" + revisioneRegole() + "}")
                .with(csrf()))
                .andExpect(status().isOk());
        comeOpt(json(post(CONTEGGI), conteggio(12)).with(csrf())).andExpect(status().isNoContent());
        comeBanco(get(CONTEGGI + "?anno=2024&trimestre=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].conteggio.valore").value(12));
    }

    private String nuovaBozza(String percorso, String codice) throws Exception {
        return nuovaBozza(percorso, codice, "MINORI");
    }

    private String nuovaBozza(String percorso, String codice, String voce) throws Exception {
        String risposta = comeBanco(json(post(percorso + "/bozze"), """
                {"codiceVersione":"%s","descrizione":"Bozza di prova",
                 "voci":[{"codice":"%s","descrizione":"Voce di prova","definizione":"Regola"}]}
                """.formatted(codice, voce)).with(csrf()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(risposta, "$.id");
    }

    private String conteggio(int valore) {
        return """
                {"anno":2024,"trimestre":1,"voci":[{"misuraId":%d,"voce":"MINORI","valore":%d}]}
                """.formatted(misura, valore);
    }

    /** Revisione delle regole delle correzioni, letta come la legge il Banco prima di salvarle. */
    private long revisioneRegole() throws Exception {
        String json = comeBanco(get(REGOLE)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.versioneRecord")).longValue();
    }

    private ResultActions comeBanco(MockHttpServletRequestBuilder richiesta) throws Exception {
        return mvc.perform(richiesta.with(user(banco.toString()).roles("BANCO")));
    }

    private ResultActions comeOpt(MockHttpServletRequestBuilder richiesta) throws Exception {
        return mvc.perform(richiesta.with(user(opt.toString()).roles("OPT")));
    }

    private ResultActions comeOperatore(MockHttpServletRequestBuilder richiesta) throws Exception {
        return mvc.perform(richiesta.with(user(operatore.toString()).roles("OPERATORE")));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder richiesta, String corpo) {
        return richiesta.contentType(MediaType.APPLICATION_JSON).content(corpo);
    }
}
