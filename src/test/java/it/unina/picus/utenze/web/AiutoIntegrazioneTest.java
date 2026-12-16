package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.DocumentoHtml;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * #425: il menu Aiuto con la catena di sicurezza reale, il login reale e PostgreSQL. Ogni ruolo raggiunge dalla
 * propria dashboard i tre contenuti. Prima dell'accesso sono disponibili soltanto le informative.
 */
@IntegrazionePostgresql
@ActiveProfiles("demo")
@TestPropertySource(properties = {"PICUS_DEMO_PASSWORD=Password-di-prova-1", "picus.utenze.resta-connesso.durata=36h"})
@DisplayName("#425 · Menu Aiuto in demo su HTTP e PostgreSQL")
class AiutoIntegrazioneTest {
    private static final List<String> AREE = List.of("banco", "opt", "operatore");
    private static final String COOKIE = "/aiuto/cookie-policy";
    private static final String PRIVACY = "/aiuto/privacy-policy";
    private static final String PREFERENZE_EMAIL = "/account/preferenze-email";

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
    @DisplayName("Ogni dashboard collega i tre contenuti e le informative conservano il menu e il ritorno all'area")
    void menuDellaDashboard(RuoloUtente ruolo) throws Exception {
        SessioneDiProva sessione = accedi(ruolo);
        String dashboard = "/" + area(ruolo) + "/dashboard";
        assertThat(pagina(sessione.get(dashboard)).conClasse("menu-account-aiuto-voce"))
            .extracting(a -> a.getAttributeValue("href")).containsExactly("/aiuto/manuale", COOKIE, PRIVACY);

        for (String percorso : List.of(COOKIE, PRIVACY)) {
            DocumentoHtml informativa = pagina(sessione.get(percorso));
            assertThat(informativa.id()).as(percorso).contains("menu-account");
            assertThat(informativa.conClasse("nav-link")).as(percorso)
                .extracting(a -> a.getAttributeValue("href")).contains(dashboard);
            assertThat(informativa.tutti("a")).as("niente preferenze email per %s in %s", ruolo, percorso)
                .extracting(a -> a.getAttributeValue("href")).doesNotContain(PREFERENZE_EMAIL);
        }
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
                containsString("datetime=\"2026-12-14\""), not(containsString("manuale-versione")),
                containsString("id=\"" + area + "-"))));
        for (String altra : AREE) {
            if (!altra.equals(area)) {
                manuale.andExpect(content().string(not(containsString("id=\"" + altra + "-"))));
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/login", "/attiva", "/recupera", "/legale/termini"})
    @DisplayName("Le pagine di accesso e i testi legali collegano entrambe le informative")
    void collegamentiPubblici(String percorso) throws Exception {
        DocumentoHtml pagina = pagina(mvc.perform(get(percorso).accept(MediaType.TEXT_HTML)));
        assertThat(pagina.tutti("a")).extracting(a -> a.getAttributeValue("href")).contains(COOKIE, PRIVACY);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {COOKIE, PRIVACY})
    @DisplayName("Le informative si aprono prima dell'accesso senza menu personale né collegamenti alle dashboard")
    void informativaPubblica(String percorso) throws Exception {
        verificaAnonima(pagina(mvc.perform(get(percorso).accept(MediaType.TEXT_HTML))));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {COOKIE, PRIVACY})
    @DisplayName("Una sessione revocata si chiude prima di mostrare l’informativa come anonimo")
    void informativaDopoRevoca(String percorso) throws Exception {
        UUID account = dati.opt("OPT revocata", "napoli");
        SessioneDiProva sessione = accesso.accedi(account);
        jdbc.update("update utenze_account set stato = 'REVOCATO' where id = ?", account);

        ResultActions risposta = sessione.get(percorso);
        verificaAnonima(pagina(risposta));
        assertThat(risposta.andReturn().getRequest().getUserPrincipal()).isNull();
        assertThat(risposta.andReturn().getRequest().getAttribute(IdentitaResolver.ATTRIBUTO_IDENTITA)).isNull();
    }

    @Test
    @DisplayName("Il login rimanda a Cookie policy e Privacy policy e non indica la durata dell'accesso")
    void loginConInformative() throws Exception {
        String html = mvc.perform(get("/login").accept(MediaType.TEXT_HTML))
            .andExpect(status().isOk())
            .andExpect(content().string(allOf(not(containsString("36 ore")), not(containsString("30 giorni")))))
            .andReturn().getResponse().getContentAsString();

        assertThat(DocumentoHtml.di(html).tutti("a")).extracting(a -> a.getAttributeValue("href"))
            .contains(COOKIE, PRIVACY);
    }

    @Test
    @DisplayName("Manuale e informative seguono la durata configurata per il cookie di accesso")
    void durataConfigurata() throws Exception {
        mvc.perform(get(COOKIE)).andExpect(status().isOk())
            .andExpect(content().string(allOf(containsString("36 ore"), not(containsString("30 giorni")))));
        // La conservazione delle proposte degli assistenti ha una durata distinta dal cookie.
        DocumentoHtml privacy = pagina(mvc.perform(get(PRIVACY)));
        assertThat(privacy.tutti("p")).extracting(DocumentoHtml::testo)
            .anySatisfy(testo -> assertThat(testo).contains("l’accesso automatico dura 36 ore")
                .doesNotContain("30 giorni"));
        accedi(RuoloUtente.OPT).get("/aiuto/manuale").andExpect(status().isOk())
            .andExpect(content().string(allOf(containsString("36 ore"), not(containsString("30 giorni")))));
    }

    private static void verificaAnonima(DocumentoHtml pagina) {
        assertThat(DocumentoHtml.testo(pagina.tutti("main").getFirst())).contains("Versione di prova");
        assertThat(pagina.id()).doesNotContain("menu-account");
        assertThat(pagina.tutti("a")).extracting(a -> a.getAttributeValue("href"))
            .doesNotContain(PREFERENZE_EMAIL).noneMatch(href -> href != null && href.contains("/dashboard"));
    }

    @Test
    @DisplayName("Un contenuto sconosciuto risponde 404 anche con la sessione")
    void contenutoSconosciuto() throws Exception {
        accedi(RuoloUtente.OPT).get("/aiuto/inesistente").andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Senza sessione il manuale rimanda all'accesso")
    void senzaSessione() throws Exception {
        mvc.perform(get("/aiuto/manuale").accept(MediaType.TEXT_HTML))
            .andExpect(status().isFound())
            .andExpect(redirectedUrl("/login"));
    }

    private static DocumentoHtml pagina(ResultActions risposta) throws Exception {
        return DocumentoHtml.di(risposta.andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
            .andReturn().getResponse().getContentAsString());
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
