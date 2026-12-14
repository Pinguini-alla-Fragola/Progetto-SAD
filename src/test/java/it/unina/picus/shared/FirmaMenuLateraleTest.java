package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

/**
 * La firma «Designed by PinguiniAllaFragola» non sta più nel piè di pagina: è in fondo al menu laterale nel browser e
 * nell'app per computer, e non c'è nell'app per iPhone e Android ({@link AppTelefono}).
 */
@IntegrazionePostgresql
@DisplayName("Firma di PinguiniAllaFragola nel menu laterale")
class FirmaMenuLateraleTest {

    private static final String FIRMA = "class=\"area-nav-firma\"";
    private static final String PIEDE = "<footer";

    private static final String SAFARI_IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) "
            + "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.1 Mobile/15E148 Safari/604.1";
    private static final String CHROME_COMPUTER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/140.0 Safari/537.36";
    private static final String APP_WINDOWS = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/140.0 Electron/38.0 "
            + "PICUS-App/1.0.3 (Windows)";
    private static final String APP_MAC = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) Electron/38.0 "
            + "PICUS-App/1.0.3 (macOS)";
    private static final String APP_LINUX = "Mozilla/5.0 (X11; Linux x86_64) Electron/38.0 PICUS-App/1.0.3 (Linux)";
    private static final String APP_IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) "
            + "AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148 PICUS-App/1.0.3 (iOS)";
    private static final String APP_IPAD = "Mozilla/5.0 (iPad; CPU OS 26_1 like Mac OS X) AppleWebKit/605.1.15 "
            + "(KHTML, like Gecko) Mobile/15E148 PICUS-App/1.0.3 (iOS)";
    private static final String APP_ANDROID = "Mozilla/5.0 (Linux; Android 15; Pixel 9) Chrome/140.0 Mobile "
            + "Safari/537.36 PICUS-App/1.0.3 (Android)";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    private List<SessioneDiProva> account;

    @BeforeEach
    void preparaAccount() throws Exception {
        DatiSintetici dati = new DatiSintetici(jdbc);
        dati.svuota();
        AccessoDiProva accesso = new AccessoDiProva(mvc, jdbc, encoder);
        UUID banco = dati.banco("Banco di prova");
        UUID opt = dati.opt("OPT di prova", "napoli");
        UUID operatore = dati.operatore("Operatore di prova", "INTERNO_BANCO", "napoli", false);
        account = List.of(accesso.accedi(banco), accesso.accedi(opt), accesso.accedi(operatore));
    }

    private static HttpHeaders agente(String userAgent) {
        HttpHeaders intestazioni = new HttpHeaders();
        intestazioni.set(HttpHeaders.USER_AGENT, userAgent);
        return intestazioni;
    }

    /** Dashboard dell'area dell'account e una pagina con il menu nel pannello laterale (il manuale). */
    private static List<String> pagineConMenu(int indice) {
        String area = List.of("banco", "opt", "operatore").get(indice);
        return List.of("/" + area + "/dashboard", "/aiuto/manuale");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {SAFARI_IPHONE, CHROME_COMPUTER, APP_WINDOWS, APP_MAC, APP_LINUX})
    @DisplayName("Nel browser e nell'app per computer la firma è in fondo al menu, una volta, e non nel piè di pagina")
    void nelMenuDelBrowserEDelComputer(String userAgent) throws Exception {
        for (int i = 0; i < account.size(); i++) {
            for (String pagina : pagineConMenu(i)) {
                String html = account.get(i).get(pagina, agente(userAgent))
                        .andExpect(status().isOk())
                        .andExpect(content().string(not(containsString(PIEDE))))
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
                assertThat(html).as(pagina).containsOnlyOnce(FIRMA)
                        .contains(FIRMA + " href=\"https://strawberrypenguin.it\" target=\"_blank\"");
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {APP_IPHONE, APP_IPAD, APP_ANDROID})
    @DisplayName("Nell'app per iPhone, iPad e Android la firma non c'è, né nel menu né in fondo alla pagina")
    void nienteFirmaNellAppPerTelefono(String userAgent) throws Exception {
        for (int i = 0; i < account.size(); i++) {
            for (String pagina : pagineConMenu(i)) {
                account.get(i).get(pagina, agente(userAgent))
                        .andExpect(status().isOk())
                        .andExpect(content().string(not(containsString(FIRMA))))
                        .andExpect(content().string(not(containsString("PinguiniAllaFragola"))))
                        .andExpect(content().string(not(containsString(PIEDE))));
            }
        }
    }

    @Test
    @DisplayName("Le pagine senza menu, come l'accesso, non hanno più la firma in basso a destra")
    void pagineSenzaMenu() throws Exception {
        SessioneDiProva anonima = SessioneDiProva.anonima(mvc);
        for (String pagina : List.of("/login", "/attiva", "/recupera", "/legale/termini", "/legale/informativa")) {
            anonima.get(pagina, agente(CHROME_COMPUTER))
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString(PIEDE))))
                    .andExpect(content().string(not(containsString("PinguiniAllaFragola"))));
        }
    }
}
