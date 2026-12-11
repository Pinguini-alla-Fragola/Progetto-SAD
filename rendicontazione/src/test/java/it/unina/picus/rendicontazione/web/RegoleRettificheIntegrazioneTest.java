package it.unina.picus.rendicontazione.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.UUID;

import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;

/**
 * Regole delle rettifiche, una per le schede delle OPT e una per quelle degli operatori: le salva solo il Banco, con la
 * revisione letta, così chi salva su una revisione superata riceve 409 invece di sovrascrivere il lavoro di un altro.
 */
@IntegrazioneServizio
@DisplayName("Regole delle rettifiche delle schede")
class RegoleRettificheIntegrazioneTest {

    private static final String PAGINA_DA_RICARICARE =
            "La pagina è stata aperta prima di un aggiornamento. Ricaricala e ripeti l'operazione.";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private CompilatoriDiProva dati;
    private Sessione banco;
    private Sessione opt;

    @BeforeEach
    void prepara() throws Exception {
        dati = new CompilatoriDiProva(jdbc);
        dati.svuota();
        banco = new Sessione(dati.banco());
        opt = new Sessione(dati.opt("OPT regole", "S-REGOLE"));
    }

    @AfterEach
    void ripristina() {
        dati.svuota();
    }

    @ParameterizedTest(name = "{0}: la revisione avanza e un salvataggio su una revisione superata riceve 409")
    @ValueSource(strings = {"/api/monitoraggio/configurazione-opt", "/api/monitoraggio/configurazione-schede"})
    void regoleConRevisione(String regole) throws Exception {
        long letta = revisione(banco.get(regole).andExpect(status().isOk())
                .andExpect(jsonPath("$.correzioniAbilitate").value(false)));

        long salvata = revisione(banco.put(regole, corpo(true, letta)).andExpect(status().isOk())
                .andExpect(jsonPath("$.correzioniAbilitate").value(true)));
        banco.put(regole, corpo(false, letta)).andExpect(status().isConflict());

        banco.get(regole).andExpect(jsonPath("$.correzioniAbilitate").value(true))
                .andExpect(jsonPath("$.versioneRecord").value(salvata));
        assertThat(salvata).as("il salvataggio fa avanzare la revisione").isNotEqualTo(letta);
    }

    @ParameterizedTest(name = "{0}: senza revisione 409, con una revisione non valida 400, e prima il controllo di accesso")
    @ValueSource(strings = {"/api/monitoraggio/configurazione-opt", "/api/monitoraggio/configurazione-schede"})
    void revisioneObbligatoria(String regole) throws Exception {
        String senzaRevisione = "{\"correzioniAbilitate\":true}";
        long letta = revisione(banco.get(regole).andExpect(status().isOk()));

        banco.put(regole, senzaRevisione).andExpect(status().isConflict())
                .andExpect(jsonPath("$.codice").value("CONFLICT"))
                .andExpect(jsonPath("$.messaggio").value(PAGINA_DA_RICARICARE));
        banco.put(regole, "{\"correzioniAbilitate\":true,\"versioneRecord\":null}").andExpect(status().isConflict());
        for (String revisione : List.of("\"uno\"", "-1", "1.5")) {
            banco.put(regole, "{\"correzioniAbilitate\":true,\"versioneRecord\":" + revisione + "}")
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.versioneRecord").isString());
        }
        assertDiniegoSenzaCorpo(opt.put(regole, senzaRevisione).andReturn().getResponse());
        assertDiniegoSenzaCorpo(opt.get(regole).andReturn().getResponse());
        banco.get(regole).andExpect(jsonPath("$.versioneRecord").value(letta));
    }

    @ParameterizedTest(name = "{0}: solo un booleano e una scadenza ISO in ora di Roma")
    @ValueSource(strings = {"/api/monitoraggio/configurazione-opt", "/api/monitoraggio/configurazione-schede"})
    void formato(String regole) throws Exception {
        for (String corpo : List.of("{}", "{\"correzioniAbilitate\":\"si\"}")) {
            banco.put(regole, corpo).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.correzioniAbilitate").isString());
        }
        for (String scadenza : List.of("\"\"", "42", "\"domani\"")) {
            banco.put(regole, "{\"correzioniAbilitate\":true,\"scadenzaCorrezioni\":" + scadenza + "}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.scadenzaCorrezioni").isString());
        }
        banco.put(regole, "{\"correzioniAbilitate\":true,\"categorie\":[]}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.regole").isString());
        long letta = revisione(banco.get(regole));
        banco.put(regole, "{\"correzioniAbilitate\":true,\"scadenzaCorrezioni\":\" 2031-03-31T22:00:00Z \","
                        + "\"versioneRecord\":" + letta + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correzioniAbilitate").value(true))
                .andExpect(jsonPath("$.scadenzaCorrezioni").value("2031-03-31T22:00:00Z"));
    }

    @ParameterizedTest(name = "le regole delle OPT non cambiano quelle degli operatori ({0})")
    @ValueSource(booleans = {true, false})
    void regoleIndipendenti(boolean abilitate) throws Exception {
        String opt = "/api/monitoraggio/configurazione-opt";
        String schede = "/api/monitoraggio/configurazione-schede";
        banco.put(opt, corpo(abilitate, revisione(banco.get(opt)))).andExpect(status().isOk());
        banco.put(schede, corpo(!abilitate, revisione(banco.get(schede)))).andExpect(status().isOk());

        banco.get(opt).andExpect(jsonPath("$.correzioniAbilitate").value(abilitate));
        banco.get(schede).andExpect(jsonPath("$.correzioniAbilitate").value(!abilitate));
    }

    private static long revisione(ResultActions risposta) throws Exception {
        Number valore = JsonPath.read(risposta.andReturn().getResponse().getContentAsString(), "$.versioneRecord");
        return valore.longValue();
    }

    private static String corpo(boolean abilitate, long revisione) {
        return "{\"correzioniAbilitate\":%s,\"scadenzaCorrezioni\":null,\"versioneRecord\":%d}"
                .formatted(abilitate, revisione);
    }

    private static void assertDiniegoSenzaCorpo(MockHttpServletResponse risposta) throws Exception {
        assertThat(risposta.getStatus()).as("atteso FORBIDDEN (403)").isEqualTo(403);
        assertThat(risposta.getContentAsString()).as("il 403 delle API ha il corpo vuoto").isEqualTo("");
    }

    /** Richieste di un account con il suo token, come le inoltra PICUS. */
    private final class Sessione {

        private final UUID account;

        private Sessione(UUID account) {
            this.account = account;
        }

        ResultActions get(String percorso) throws Exception {
            return mvc.perform(MockMvcRequestBuilders.get(percorso).with(dati.token(account)));
        }

        ResultActions put(String percorso, String corpo) throws Exception {
            return mvc.perform(MockMvcRequestBuilders.put(percorso).with(dati.token(account))
                    .contentType(MediaType.APPLICATION_JSON).content(corpo));
        }
    }
}
