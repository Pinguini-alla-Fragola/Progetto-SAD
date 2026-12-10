package it.unina.picus.comunicazioni.web;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Il riepilogo del Banco legge le conferme dall'elenco delle inviate, senza una richiesta di riscontri per ogni
 * comunicazione. Il conteggio delle conferme compare solo in quell'elenco, riservato al Banco.
 */
@IntegrazionePostgresql
@DisplayName("Conferme nell'elenco delle comunicazioni inviate")
class ConfermeElencoInviateTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private PlatformTransactionManager transazioni;

    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();

    private UUID banco;
    private UUID optA;
    private UUID optB;

    @BeforeEach
    void prepara() {
        svuotaDati();
        var dati = new DatiSintetici(jdbc);
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();
        banco = dati.banco("Banco di prova");
        optA = dati.opt("OPT A", "napoli");
        optB = dati.opt("OPT B", "napoli");
    }

    @AfterEach
    void svuotaDati() {
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> new DatiSintetici(jdbc).svuota());
    }

    @Test
    @DisplayName("Ogni comunicazione inviata porta destinatari e conferme")
    void confermeNellElenco() throws Exception {
        UUID confermata = invia("Confermata in parte");
        invia("Ancora da confermare");
        come(optA).post("/api/comunicazioni/{id}/ricezione", null, confermata).andExpect(status().isOk());

        come(banco).get("/api/comunicazioni/inviate?pagina=0").andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[?(@.titolo == 'Ancora da confermare')].destinatari").value(contains(2)))
                .andExpect(jsonPath("$.elementi[?(@.titolo == 'Ancora da confermare')].confermate").value(contains(0)))
                .andExpect(jsonPath("$.elementi[?(@.titolo == 'Confermata in parte')].destinatari").value(contains(2)))
                .andExpect(jsonPath("$.elementi[?(@.titolo == 'Confermata in parte')].confermate").value(contains(1)));
    }

    @Test
    @DisplayName("Chi riceve la comunicazione non vede le conferme degli altri destinatari")
    void confermeSoloAlBanco() throws Exception {
        UUID id = invia("Avviso di prova");
        come(optA).post("/api/comunicazioni/{id}/ricezione", null, id).andExpect(status().isOk());

        come(optB).get("/api/comunicazioni/ricevute?pagina=0").andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[0]", not(hasKey("confermate"))));
        come(optB).get("/api/comunicazioni/{id}", id).andExpect(status().isOk())
                .andExpect(jsonPath("$", not(hasKey("confermate"))));
        come(banco).get("/api/comunicazioni/{id}", id).andExpect(status().isOk())
                .andExpect(jsonPath("$", not(hasKey("confermate"))));
    }

    @Test
    @DisplayName("La ricerca usa le regole degli altri elenchi: parole senza accenti, dimensione, errori sul parametro")
    void ricercaComeGliAltriElenchi() throws Exception {
        invia("Incontro in Città");
        invia("Raccolta di primavera");

        come(banco).get("/api/comunicazioni/inviate?testo=citta incontro").andExpect(status().isOk())
                .andExpect(jsonPath("$.totale").value(1))
                .andExpect(jsonPath("$.elementi[0].titolo").value("Incontro in Città"));
        come(banco).get("/api/comunicazioni/inviate?dimensione=1&pagina=1").andExpect(status().isOk())
                .andExpect(jsonPath("$.dimensione").value(1))
                .andExpect(jsonPath("$.totale").value(2))
                .andExpect(jsonPath("$.elementi.length()").value(1));
        come(banco).get("/api/comunicazioni/inviate?genere=altro").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messaggio").value("Controlla i parametri dell'elenco"))
                .andExpect(jsonPath("$.campi.genere").exists());
    }

    private UUID invia(String titolo) throws Exception {
        String json = """
                {"titolo": "%s", "contenuto": "Testo sintetico", "destinatariTipo": "GRUPPO_OPT", "gruppo": ["%s", "%s"]}
                """.formatted(titolo, optA, optB);
        String corpo = come(banco).post("/api/comunicazioni", json).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(corpo, "$.id"));
    }

    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }
}
