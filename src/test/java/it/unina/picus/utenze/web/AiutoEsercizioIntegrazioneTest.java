package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.DocumentoHtml;
import it.unina.picus.shared.IntegrazionePostgresql;

@IntegrazionePostgresql
@DisplayName("#422 · Senza il profilo demo le informative di collaudo non sono pubblicate")
class AiutoEsercizioIntegrazioneTest {

    private static final String COOKIE = "/aiuto/cookie-policy";
    private static final String PRIVACY = "/aiuto/privacy-policy";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/login", "/attiva", "/recupera", "/legale/termini", "/legale/informativa"})
    @DisplayName("Le pagine pubbliche non rimandano alle bozze")
    void collegamentiAssenti(String percorso) throws Exception {
        mvc.perform(get(percorso)).andExpect(status().isOk())
            .andExpect(content().string(not(containsString(COOKIE))))
            .andExpect(content().string(not(containsString(PRIVACY))));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {COOKIE, PRIVACY})
    @DisplayName("I due indirizzi non consentono accesso anonimo fuori dalla demo")
    void senzaSessione(String percorso) throws Exception {
        mvc.perform(get(percorso).accept(MediaType.TEXT_HTML))
            .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
    }

    @Test
    @DisplayName("Con una sessione resta il manuale, le bozze sono in arrivo e rispondono 404")
    void conSessione() throws Exception {
        var dati = new DatiSintetici(jdbc);
        dati.svuota();
        var sessione = new AccessoDiProva(mvc, jdbc, encoder).accedi(dati.opt("OPT Aiuto", "napoli"));
        String html = sessione.get("/aiuto/manuale").andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("Manuale d’uso", "30 giorni").doesNotContain(COOKIE, PRIVACY);
        var menu = DocumentoHtml.di(html).conClasse("menu-account-aiuto").getFirst();
        assertThat(DocumentoHtml.dentro(menu, "li")).extracting(DocumentoHtml::testo)
            .containsExactly("Manuale d’uso", "Cookie policy In arrivo", "Privacy policy In arrivo");
        for (String percorso : List.of(COOKIE, PRIVACY)) {
            sessione.get(percorso).andExpect(status().isNotFound());
        }
    }
}
