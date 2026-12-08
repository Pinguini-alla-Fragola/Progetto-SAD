package it.unina.picus.shared;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Un corpo JSON con una chiave ripetuta è ambiguo: nessuna API di scrittura sceglie uno dei due valori, tutte
 * rispondono 400 con il messaggio comune dei dati illeggibili e senza ripetere i valori ricevuti.
 */
@IntegrazionePostgresql
@DisplayName("Chiavi duplicate rifiutate da tutte le API di scrittura JSON")
class ChiaviDuplicateApiTest {

    private static final String VALORE_SEGRETO = "valore-da-non-ripetere";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private SessioneDiProva banco;
    private SessioneDiProva opt;
    private SessioneDiProva anonima;

    @BeforeEach
    void prepara() throws Exception {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        var accesso = new AccessoDiProva(mvc, jdbc, encoder);
        banco = accesso.accedi(dati.banco("Banco chiavi duplicate"));
        opt = accesso.accedi(dati.opt("OPT chiavi duplicate", "napoli"));
        anonima = SessioneDiProva.anonima(mvc);
    }

    @AfterEach
    void ripristina() {
        dati.svuota();
    }

    static Stream<Arguments> scritture() {
        String testo = "\"primo\"";
        String segreto = "\"" + VALORE_SEGRETO + "\"";
        return Stream.of(
                Arguments.of("BANCO", "POST", "/api/catalogo/misure", "codice", testo, segreto),
                Arguments.of("BANCO", "POST", "/api/comunicazioni", "titolo", testo, segreto),
                Arguments.of("BANCO", "POST", "/api/utenze/operatori", "nome", testo, segreto),
                Arguments.of("BANCO", "POST", "/api/opt", "nome", testo, segreto),
                Arguments.of("BANCO", "PUT", "/api/monitoraggio/configurazione-opt", "correzioniAbilitate", "true",
                        "false"),
                Arguments.of("BANCO", "PUT", "/api/monitoraggio/configurazione-schede", "correzioniAbilitate", "true",
                        "false"),
                Arguments.of("OPT", "POST", "/api/monitoraggio/schede?anno=2026&trimestre=2", "ore", "1", "2"),
                Arguments.of("OPT", "POST", "/api/richieste", "description", testo, segreto),
                Arguments.of("OPT", "PUT", "/api/opt/profilo/sede", "indirizzo", testo, segreto),
                Arguments.of("OPT", "PUT", "/api/catalogo/offerte-opt/misure/1", "tramiteProfessionista", "true",
                        "false"),
                Arguments.of("ANONIMA", "POST", "/api/auth/recupera", "email", testo, segreto));
    }

    @ParameterizedTest(name = "{1} {2}")
    @MethodSource("scritture")
    @DisplayName("La chiave ripetuta dà 400 con il messaggio dei dati illeggibili")
    void chiaveRipetuta(String chi, String metodo, String percorso, String chiave, String primo, String secondo)
            throws Exception {
        String corpo = "{\"" + chiave + "\":" + primo + ",\"" + chiave + "\":" + secondo + "}";
        SessioneDiProva sessione = switch (chi) {
            case "BANCO" -> banco;
            case "OPT" -> opt;
            default -> anonima;
        };

        ResultActions esito = "PUT".equals(metodo) ? sessione.put(percorso, corpo) : sessione.post(percorso, corpo);

        esito.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messaggio").value(ErroriFormatoApi.FORMATO_NON_VALIDO))
                .andExpect(content().string(not(containsString(VALORE_SEGRETO))));
    }
}
