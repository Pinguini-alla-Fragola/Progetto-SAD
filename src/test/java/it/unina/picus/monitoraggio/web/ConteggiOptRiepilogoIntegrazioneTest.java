package it.unina.picus.monitoraggio.web;

import static it.unina.picus.shared.ClientHttp.assertDiniegoSenzaCorpo;
import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Il riepilogo del Banco porta in una sola risposta le righe di tutte le OPT e i totali per misura e voce, ricavati
 * dalla stessa lettura: dettaglio e totali non possono divergere. I totali sono esatti anche oltre il limite degli
 * interi di JavaScript e il browser li mostra senza ricalcolarli.
 */
@IntegrazionePostgresql
@DisplayName("Riepilogo dei conteggi OPT per il Banco: righe e totali dalla stessa lettura")
class ConteggiOptRiepilogoIntegrazioneTest {

    private static final String CONTEGGI = "/api/monitoraggio/conteggi-opt";
    private static final String RIEPILOGO = CONTEGGI + "/riepilogo";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private AccessoDiProva accesso;

    private long m01;
    private long m02;
    private UUID optA;
    private UUID optB;
    private UUID banco;
    private UUID operatore;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        m01 = dati.misura("M01");
        m02 = dati.misura("M02");
        optA = dati.opt("OPT Alfa riepilogo", "napoli");
        optB = dati.opt("OPT Beta riepilogo", "portici");
        banco = dati.banco("Banco riepilogo");
        operatore = dati.operatore("Operatore riepilogo", "INTERNO_BANCO", "napoli", false, m01);
    }

    @AfterEach
    void ripristina() {
        dati.svuota();
    }

    @Test
    @DisplayName("Il Banco riceve i totali tra le OPT, distinti per misura e voce ed esatti oltre il limite di JavaScript")
    void totaliTraLeOpt() throws Exception {
        registra(accesso.accedi(optA), 2025, 1, voce(m01, "MINORI", 9_007_199_254_740_991L), voce(m01, "ANZIANI", 0));
        registra(accesso.accedi(optB), 2025, 1, voce(m01, "MINORI", 2), voce(m02, "MINORI", 40));
        registra(accesso.accedi(optA), 2025, 2, voce(m01, "MINORI", 5));
        SessioneDiProva sBanco = accesso.accedi(banco);

        sBanco.get(RIEPILOGO + "?anno=2025&trimestre=1").andExpect(status().isOk())
                .andExpect(jsonPath("$.righe.length()").value(4))
                .andExpect(jsonPath("$.totali.length()").value(3))
                .andExpect(jsonPath(totaleDi(m01, "MINORI")).value(contains("9007199254740993")))
                .andExpect(jsonPath(totaleDi(m01, "ANZIANI")).value(contains(0)))
                .andExpect(jsonPath(totaleDi(m02, "MINORI")).value(contains(40)))
                .andExpect(jsonPath(totaleDi(m02, "ANZIANI")).isEmpty());
        sBanco.get(RIEPILOGO + "?anno=2025&trimestre=1&annoFine=2025&trimestreFine=2").andExpect(status().isOk())
                .andExpect(jsonPath(totaleDi(m01, "MINORI")).value(contains("9007199254740998")));
        sBanco.get(RIEPILOGO + "?anno=2024&trimestre=4").andExpect(status().isOk())
                .andExpect(jsonPath("$.righe.length()").value(0))
                .andExpect(jsonPath("$.totali.length()").value(0));
    }

    @Test
    @DisplayName("Le righe del riepilogo hanno lo stesso formato e lo stesso contenuto della consultazione di tutte le OPT")
    void righeComeLaConsultazione() throws Exception {
        registra(accesso.accedi(optA), 2025, 1, voce(m01, "MINORI", 9_007_199_254_740_991L));
        registra(accesso.accedi(optA), 2025, 2, voce(m01, "MINORI", 2));
        registra(accesso.accedi(optB), 2025, 1, voce(m01, "MINORI", 0), voce(m02, "ANZIANI", 7));
        SessioneDiProva sBanco = accesso.accedi(banco);
        String periodo = "?anno=2025&trimestre=1&annoFine=2025&trimestreFine=2";

        String consultazione = sBanco.get(CONTEGGI + periodo).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String riepilogo = sBanco.get(RIEPILOGO + periodo).andExpect(status().isOk())
                .andExpect(jsonPath("$.righe[?(@.optId == '" + optA + "')].conteggio.valore")
                        .value(contains("9007199254740993")))
                .andReturn().getResponse().getContentAsString();

        Object righeConsultazione = JsonPath.read(consultazione, "$");
        Object righeRiepilogo = JsonPath.read(riepilogo, "$.righe");
        assertEquals(righeConsultazione, righeRiepilogo);
    }

    @Test
    @DisplayName("Il riepilogo di tutte le OPT è riservato al Banco")
    void soloBanco() throws Exception {
        assertDiniegoSenzaCorpo(accesso.accedi(optA).get(RIEPILOGO + "?anno=2025&trimestre=1").andReturn().getResponse());
        assertDiniegoSenzaCorpo(accesso.accedi(operatore).get(RIEPILOGO + "?anno=2025&trimestre=1")
                .andReturn().getResponse());
    }

    @Test
    @DisplayName("Il periodo finale va indicato per intero, come nella consultazione")
    void periodoFinaleIncompleto() throws Exception {
        accesso.accedi(banco).get(RIEPILOGO + "?anno=2025&trimestre=1&annoFine=2025").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.trimestreFine").exists());
    }

    @Test
    @DisplayName("Il vecchio indirizzo dei soli totali non esiste più")
    void totaliSeparatiRimossi() throws Exception {
        accesso.accedi(banco).get(CONTEGGI + "/totali?anno=2025&trimestre=1").andExpect(status().isNotFound());
    }

    private static String totaleDi(long misuraId, String voce) {
        return "$.totali[?(@.misuraId == " + misuraId + " && @.voce == '" + voce + "')].valore";
    }

    private static ResultActions registra(SessioneDiProva sessione, int anno, int trimestre, String... voci)
            throws Exception {
        String corpo = """
                {"anno":%d,"trimestre":%d,"voci":[%s]}
                """.formatted(anno, trimestre, String.join(",", voci));
        return sessione.post(CONTEGGI, corpo).andExpect(status().isNoContent());
    }

    private static String voce(long misuraId, String codice, long valore) {
        return """
                {"misuraId":%d,"voce":"%s","valore":%d}
                """.formatted(misuraId, codice, valore);
    }
}
