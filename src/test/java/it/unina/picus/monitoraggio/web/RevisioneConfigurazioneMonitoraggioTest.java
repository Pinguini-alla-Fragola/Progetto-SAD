package it.unina.picus.monitoraggio.web;

import static it.unina.picus.shared.ClientHttp.assertDiniegoSenzaCorpo;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Regole delle rettifiche e pubblicazioni portano la revisione letta dal client: chi salva su una revisione
 * superata riceve 409 invece di sovrascrivere senza avviso il lavoro di un altro utente del Banco.
 */
@IntegrazionePostgresql
@DisplayName("Revisione attesa su regole delle rettifiche e pubblicazioni")
class RevisioneConfigurazioneMonitoraggioTest {

    private static final String REGOLE = "/api/monitoraggio/configurazione-opt";
    private static final String OPT = "/api/monitoraggio/tracciati/TM-OPT-01";
    private static final String PAGINA_DA_RICARICARE =
            "La pagina è stata aperta prima di un aggiornamento. Ricaricala e ripeti l'operazione.";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private SessioneDiProva banco;
    private SessioneDiProva opt;

    @BeforeEach
    void prepara() throws Exception {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        var accesso = new AccessoDiProva(mvc, jdbc, encoder);
        banco = accesso.accedi(dati.banco("Banco revisioni"));
        opt = accesso.accedi(dati.opt("OPT revisioni", "napoli"));
    }

    @AfterEach
    void ripristina() {
        jdbc.update("""
                delete from monitoraggio_configurazioni_trimestre where versione_id in
                (select id from monitoraggio_versioni_categorie where codice_versione like 'prova-rev-%')
                """);
        jdbc.update("delete from monitoraggio_versioni_categorie where codice_versione like 'prova-rev-%'");
        dati.svuota();
    }

    @Test
    @DisplayName("Le regole mostrano la revisione e un salvataggio su una revisione superata riceve 409")
    void regoleConRevisione() throws Exception {
        long letta = revisione(banco.get(REGOLE).andExpect(status().isOk())
                .andExpect(jsonPath("$.versioneRecord").isNumber()));

        long salvata = revisione(banco.put(REGOLE, regole(true, letta)).andExpect(status().isOk())
                .andExpect(jsonPath("$.correzioniAbilitate").value(true)));
        banco.put(REGOLE, regole(false, letta)).andExpect(status().isConflict());

        banco.get(REGOLE).andExpect(jsonPath("$.correzioniAbilitate").value(true))
                .andExpect(jsonPath("$.versioneRecord").value(salvata));
        if (salvata == letta) {
            throw new AssertionError("Il salvataggio deve far avanzare la revisione");
        }
    }

    @Test
    @DisplayName("Senza revisione le regole non si salvano: 409 con l'invito a ricaricare la pagina, dopo il controllo di accesso")
    void revisioneRegoleObbligatoria() throws Exception {
        String senzaRevisione = "{\"correzioniAbilitate\":true}";
        long letta = revisione(banco.get(REGOLE).andExpect(status().isOk()));

        banco.put(REGOLE, senzaRevisione).andExpect(status().isConflict())
                .andExpect(jsonPath("$.codice").value("CONFLICT"))
                .andExpect(jsonPath("$.messaggio").value(PAGINA_DA_RICARICARE));
        banco.put(REGOLE, "{\"correzioniAbilitate\":true,\"versioneRecord\":null}").andExpect(status().isConflict());
        banco.put(REGOLE, "{\"correzioniAbilitate\":true,\"versioneRecord\":\"uno\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.versioneRecord").exists());
        banco.put(REGOLE, "{\"correzioniAbilitate\":true,\"versioneRecord\":-1}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.versioneRecord").exists());
        assertDiniegoSenzaCorpo(opt.put(REGOLE, senzaRevisione).andReturn().getResponse());
        banco.get(REGOLE).andExpect(jsonPath("$.versioneRecord").value(letta));
    }

    @Test
    @DisplayName("Due pubblicazioni con la stessa revisione: la seconda riceve 409")
    void pubblicazioniConLaStessaRevisione() throws Exception {
        String risposta = banco.post(OPT + "/bozze", bozza("prova-rev-doppia")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(risposta, "$.id"));
        long revisione = ((Number) JsonPath.read(risposta, "$.versioneRecord")).longValue();
        String pubblica = OPT + "/versioni/{id}/pubblica";

        banco.post(pubblica, pubblicazione(2031, 1, revisione), id).andExpect(status().isOk());
        banco.post(pubblica, pubblicazione(2031, 2, revisione), id).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("La pubblicazione senza revisione riceve 409 con l'invito a ricaricare la pagina e la bozza resta tale")
    void revisionePubblicazioneObbligatoria() throws Exception {
        String risposta = banco.post(OPT + "/bozze", bozza("prova-rev-senza")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(risposta, "$.id"));

        banco.post(OPT + "/versioni/{id}/pubblica", "{\"anno\":2031,\"trimestre\":3}", id)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.messaggio").value(PAGINA_DA_RICARICARE));
        banco.get(OPT + "/versioni/{id}", id).andExpect(status().isOk()).andExpect(jsonPath("$.stato").value("BOZZA"));
    }

    @Test
    @DisplayName("Una revisione non intera rifiuta la pubblicazione con 400 e la bozza resta tale")
    void pubblicazioneConRevisioneNonIntera() throws Exception {
        UUID id = nuovaBozza("prova-rev-non-intera");

        for (String revisione : List.of("1.5", "-0.5", "\"1\"")) {
            banco.post(OPT + "/versioni/{id}/pubblica",
                            "{\"anno\":2031,\"trimestre\":1,\"versioneRecord\":" + revisione + "}", id)
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.versioneRecord").exists());
        }
        banco.get(OPT + "/versioni/{id}", id).andExpect(status().isOk()).andExpect(jsonPath("$.stato").value("BOZZA"));
    }

    @Test
    @DisplayName("Una revisione non intera rifiuta la modifica della bozza con 400 e la bozza non cambia")
    void bozzaConRevisioneNonIntera() throws Exception {
        UUID id = nuovaBozza("prova-rev-bozza-non-intera");

        for (String revisione : List.of("1.5", "0.5")) {
            banco.put(OPT + "/bozze/{id}", """
                    {"versioneRecord":%s,"descrizione":"Bozza modificata",
                     "voci":[{"codice":"MINORI","descrizione":"Voce sintetica","definizione":"Regola sintetica"}]}
                    """.formatted(revisione), id)
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.versioneRecord").exists());
        }
        banco.get(OPT + "/versioni/{id}", id).andExpect(status().isOk())
                .andExpect(jsonPath("$.descrizione").value("Bozza sintetica"));
    }

    private UUID nuovaBozza(String codice) throws Exception {
        String risposta = banco.post(OPT + "/bozze", bozza(codice)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(risposta, "$.id"));
    }

    private static long revisione(org.springframework.test.web.servlet.ResultActions risposta) throws Exception {
        Number valore = JsonPath.read(risposta.andReturn().getResponse().getContentAsString(), "$.versioneRecord");
        return valore.longValue();
    }

    private static String regole(boolean abilitate, long revisione) {
        return "{\"correzioniAbilitate\":%s,\"scadenzaCorrezioni\":null,\"versioneRecord\":%d}"
                .formatted(abilitate, revisione);
    }

    private static String pubblicazione(int anno, int trimestre, long revisione) {
        return "{\"anno\":%d,\"trimestre\":%d,\"versioneRecord\":%d}".formatted(anno, trimestre, revisione);
    }

    private static String bozza(String codice) {
        return """
                {"codiceVersione":"%s","descrizione":"Bozza sintetica",
                 "voci":[{"codice":"MINORI","descrizione":"Voce sintetica","definizione":"Regola sintetica"}]}
                """.formatted(codice);
    }
}
