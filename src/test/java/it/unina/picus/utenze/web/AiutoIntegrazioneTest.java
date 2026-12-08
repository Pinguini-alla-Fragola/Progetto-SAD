package it.unina.picus.utenze.web;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * #425: il menu Aiuto con la catena di sicurezza reale, il login reale e PostgreSQL. Ogni ruolo raggiunge il manuale
 * dal menu della propria dashboard e legge solo il proprio capitolo; le informative in arrivo non hanno pagina e
 * senza sessione il manuale rimanda all'accesso.
 */
@IntegrazionePostgresql
@DisplayName("#425 · Menu Aiuto su HTTP e PostgreSQL")
class AiutoIntegrazioneTest {
    private static final List<String> AREE = List.of("banco", "opt", "operatore");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private AccessoDiProva accesso;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("Il menu della dashboard collega il manuale senza versione e lascia «In arrivo» le informative")
    void menuDellaDashboard(RuoloUtente ruolo) throws Exception {
        accedi(ruolo).get("/" + area(ruolo) + "/dashboard")
            .andExpect(status().isOk())
            .andExpect(content().string(allOf(containsString("href=\"/aiuto/manuale\""),
                not(containsString("menu-account-versione")), containsString("Cookie policy"),
                containsString("Privacy policy"),
                containsString("In arrivo"), not(containsString("href=\"/aiuto/cookie-policy\"")),
                not(containsString("href=\"/aiuto/privacy-policy\"")))));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("Il manuale si apre per ogni ruolo con titolo, data di aggiornamento e il solo capitolo del ruolo")
    void manualeDelRuolo(RuoloUtente ruolo) throws Exception {
        String area = area(ruolo);

        ResultActions manuale = accedi(ruolo).get("/aiuto/manuale")
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
            .andExpect(content().string(allOf(containsString("<h1>Manuale d’uso</h1>"),
                containsString("datetime=\"2026-12-07\""), not(containsString("manuale-versione")),
                containsString("id=\"" + area + "-"))));
        for (String altra : AREE) {
            if (!altra.equals(area)) {
                manuale.andExpect(content().string(not(containsString("id=\"" + altra + "-"))));
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/aiuto/cookie-policy", "/aiuto/privacy-policy", "/aiuto/inesistente"})
    @DisplayName("Un contenuto in arrivo o sconosciuto risponde 404 anche con la sessione")
    void contenutoNonPubblicato(String percorso) throws Exception {
        accedi(RuoloUtente.OPT).get(percorso).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Senza sessione il manuale rimanda all'accesso")
    void senzaSessione() throws Exception {
        mvc.perform(get("/aiuto/manuale").accept(MediaType.TEXT_HTML))
            .andExpect(status().isFound())
            .andExpect(redirectedUrl("/login"));
    }

    private SessioneDiProva accedi(RuoloUtente ruolo) throws Exception {
        UUID account = switch (ruolo) {
            case BANCO -> dati.banco("Banco Aiuto");
            case OPT -> dati.opt("OPT Aiuto", "napoli");
            case OPERATORE -> dati.operatore("Operatore Aiuto", "INTERNO_BANCO", "napoli", false, dati.misura("M01"));
        };
        return accesso.accedi(account);
    }

    private static String area(RuoloUtente ruolo) {
        return ruolo.name().toLowerCase(Locale.ROOT);
    }
}
