package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.DocumentoHtml;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService;
import it.unina.picus.utenze.interno.dominio.TestoLegale;

/*
Termini e misurazione delle aperture (#262, #322): OPT e operatori li vedono all'attivazione con due caselle, i Termini
obbligatori e la misurazione già selezionata, da togliere per escludersi; le scelte si registrano separate, con la
versione del testo mostrato e l'istante, e un'accettazione su un testo cambiato nel frattempo si rifiuta con 409. Il
Banco attiva come prima. Senza scelte la misurazione vale; dal profilo OPT e operatori se ne escludono o ci tornano. I
testi di prova sono pubblici.
*/
@IntegrazionePostgresql
@Tag("issue-322")
@DisplayName("Termini e misurazione delle aperture")
class ConsensiAccountTest {

    private static final String PASSWORD = "Password-consensi-262";
    private static final String CONSENSI = "/api/account/consensi";
    private static final String MISURAZIONE = "/api/account/consensi/misurazione";
    private static final String TERMINI = TestoLegale.TERMINI.versione();
    private static final String INFORMATIVA = TestoLegale.INFORMATIVA.versione();
    private static final String SUPERATA = "prova-2020-01-01";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private AttivazioneUtenzaService attivazione;

    @Autowired
    private TransactionTemplate transazioni;

    private DatiSintetici dati;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"OPT", "OPERATORE"})
    @DisplayName("Senza i Termini accettati l'account resta in attesa e il link resta valido")
    void senzaTerminiNessunaAttivazione(String ruolo) throws Exception {
        UUID account = inAttesa(RuoloUtente.valueOf(ruolo));
        String link = link(account, RuoloUtente.valueOf(ruolo));

        verifica(link).andExpect(jsonPath("$.consensiRichiesti").value(true))
                .andExpect(jsonPath("$.versioneTermini").value(TERMINI))
                .andExpect(jsonPath("$.versioneInformativa").value(INFORMATIVA));
        attiva(link, false, true)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.accettaTermini").isNotEmpty());
        attiva(link, null, null).andExpect(status().isBadRequest());

        assertThat(stato(account)).isEqualTo("IN_ATTESA_DI_ATTIVAZIONE");
        assertThat(scelte(account)).isEmpty();
        verifica(link).andExpect(jsonPath("$.valido").value(true));
    }

    @ParameterizedTest(name = "misurazione {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("Con i Termini accettati l'account si attiva e le due scelte si registrano separate, con la versione")
    void attivazioneConLeScelte(boolean misurazione) throws Exception {
        UUID opt = inAttesa(RuoloUtente.OPT);

        attiva(link(opt, RuoloUtente.OPT), true, misurazione).andExpect(status().isOk());

        assertThat(stato(opt)).isEqualTo("ATTIVO");
        assertThat(scelte(opt)).containsExactly(
                List.of("TERMINI", true, TestoLegale.TERMINI.versione()),
                List.of("MISURAZIONE_APERTURE", misurazione, TestoLegale.INFORMATIVA.versione()));
        sessione(opt).get(CONSENSI)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.termini.accettati").value(true))
                .andExpect(jsonPath("$.termini.versione").value(TestoLegale.TERMINI.versione()))
                .andExpect(jsonPath("$.termini.sceltaIl").isNotEmpty())
                .andExpect(jsonPath("$.misurazione.attiva").value(misurazione))
                .andExpect(jsonPath("$.misurazione.indirizzo").value("/legale/informativa"));
    }

    @Test
    @DisplayName("Un consenso su un testo cambiato dopo l'apertura della pagina risponde 409 e il link resta valido")
    void testiCambiatiDuranteLAttivazione() throws Exception {
        UUID opt = inAttesa(RuoloUtente.OPT);
        String link = link(opt, RuoloUtente.OPT);

        attiva(link, true, false, SUPERATA, INFORMATIVA)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codice").value("TESTI_CAMBIATI"));
        attiva(link, true, true, TERMINI, SUPERATA)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codice").value("TESTI_CAMBIATI"));
        attiva(link, true, true, TERMINI, null).andExpect(status().isConflict());
        assertThat(stato(opt)).isEqualTo("IN_ATTESA_DI_ATTIVAZIONE");
        assertThat(scelte(opt)).isEmpty();
        verifica(link).andExpect(jsonPath("$.valido").value(true));

        attiva(link, true, false, TERMINI, SUPERATA).andExpect(status().isOk());
        assertThat(scelte(opt)).as("l'esclusione vale su ogni versione").containsExactly(
                List.of("TERMINI", true, TERMINI), List.of("MISURAZIONE_APERTURE", false, INFORMATIVA));
    }

    @Test
    @DisplayName("Il Banco attiva senza caselle e senza registrare scelte")
    void bancoSenzaCaselle() throws Exception {
        UUID banco = inAttesa(RuoloUtente.BANCO);
        String link = link(banco, RuoloUtente.BANCO);

        verifica(link).andExpect(jsonPath("$.consensiRichiesti").value(false))
                .andExpect(jsonPath("$.versioneTermini").doesNotExist());
        attiva(link, null, null, null, null).andExpect(status().isOk());

        assertThat(stato(banco)).isEqualTo("ATTIVO");
        assertThat(scelte(banco)).isEmpty();
    }

    @Test
    @DisplayName("Dal profilo l'operatore si esclude su ogni versione e torna sull'informativa letta, con lo storico")
    void sceltaDalProfilo() throws Exception {
        UUID operatore = dati.operatore("Operatore", "INTERNO_BANCO", "napoli", false);
        SessioneDiProva sessione = sessione(operatore);

        sessione.get(CONSENSI).andExpect(jsonPath("$.misurazione.attiva").value(true))
                .andExpect(jsonPath("$.misurazione.versione").doesNotExist())
                .andExpect(jsonPath("$.termini.accettati").value(false));
        sessione.put(MISURAZIONE, "{\"consenso\":false,\"versione\":\"" + SUPERATA + "\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.misurazione.attiva").value(false))
                .andExpect(jsonPath("$.misurazione.consenso").value(false));
        sessione.put(MISURAZIONE, "{\"consenso\":true,\"versione\":\"" + SUPERATA + "\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codice").value("TESTI_CAMBIATI"));
        sessione.put(MISURAZIONE, "{\"consenso\":true}").andExpect(status().isConflict());
        sessione.put(MISURAZIONE, "{\"consenso\":true,\"versione\":\"" + INFORMATIVA + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.misurazione.attiva").value(true))
                .andExpect(jsonPath("$.misurazione.versione").value(INFORMATIVA));
        sessione.put(MISURAZIONE, "{\"consenso\":\"si\"}").andExpect(status().isBadRequest());
        sessione.put(MISURAZIONE, "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.consenso").isNotEmpty());
        sessione.put(MISURAZIONE, "{\"consenso\":true,\"altro\":1}").andExpect(status().isBadRequest());

        assertThat(scelte(operatore)).extracting(scelta -> scelta.get(1)).containsExactly(false, true);
    }

    @Test
    @DisplayName("Il Banco non ha preferenze sulla misurazione; senza sessione le API sono negate")
    void soloOptEOperatori() throws Exception {
        SessioneDiProva banco = sessione(dati.banco("Banco"));

        banco.get(CONSENSI).andExpect(status().isForbidden());
        banco.put(MISURAZIONE, "{\"consenso\":true,\"versione\":\"" + INFORMATIVA + "\"}")
                .andExpect(status().isForbidden());
        mvc.perform(get(CONSENSI).accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Il link delle email porta OPT e operatori al profilo, dopo l'accesso")
    void linkDellePreferenze() throws Exception {
        sessione(dati.opt("OPT", "napoli")).get("/account/preferenze-email")
                .andExpect(redirectedUrl("/opt/dashboard#profilo"));
        sessione(dati.operatore("Operatore", "INTERNO_BANCO", "napoli", false)).get("/account/preferenze-email")
                .andExpect(redirectedUrl("/operatore/dashboard#sicurezza"));
        String login = mvc.perform(get("/account/preferenze-email").accept(MediaType.TEXT_HTML))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        assertThat(URI.create(login).getPath()).as("senza sessione si passa dal login").isEqualTo("/login");
    }

    @ParameterizedTest(name = "/legale/{0}")
    @ValueSource(strings = {"termini", "informativa"})
    @DisplayName("Termini e informativa sono pubblici e dicono che sono versioni di prova")
    void testiPubblici(String nome) throws Exception {
        mvc.perform(get("/legale/" + nome))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Versione di prova")))
                .andExpect(content().string(containsString(TestoLegale.valueOf(nome.toUpperCase(Locale.ROOT)).versione())))
                .andExpect(content().string(containsString("href=\"/legale/termini\"")))
                .andExpect(content().string(containsString("href=\"/legale/informativa\"")))
                .andExpect(content().string(not(containsString("th:"))));
        mvc.perform(get("/legale/privacy")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("L’informativa distingue il pixel dalle due modalità di conferma della lettura in PICUS")
    void informativaDistingueApertureEConferme() throws Exception {
        DocumentoHtml pagina = DocumentoHtml.di(mvc.perform(get(TestoLegale.INFORMATIVA.indirizzo()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(pagina.tutti("p")).extracting(DocumentoHtml::testo).anySatisfy(testo -> assertThat(testo)
                .contains("pixel nell’email non vale come conferma di lettura",
                        "Di norma, PICUS registra la conferma quando apri per la prima volta",
                        "conferma esplicita", "«Confermo la lettura»", "anche se hai scelto di escluderti"));
    }

    private UUID inAttesa(RuoloUtente ruolo) {
        UUID id = switch (ruolo) {
            case OPT -> dati.opt("OPT da attivare", "napoli");
            case OPERATORE -> dati.operatore("Operatore da attivare", "INTERNO_BANCO", "napoli", false);
            case BANCO -> dati.banco("Banco da attivare");
        };
        jdbc.update("update utenze_account set stato = 'IN_ATTESA_DI_ATTIVAZIONE', password_hash = null where id = ?",
                id);
        return id;
    }

    private String link(UUID account, RuoloUtente ruolo) {
        return transazioni.execute(stato -> attivazione.rigeneraTokenPerAccount(account, ruolo).tokenInChiaro());
    }

    private ResultActions verifica(String link) throws Exception {
        return mvc.perform(post("/api/auth/attiva/verifica").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + link + "\"}"))
                .andExpect(status().isOk());
    }

    /** Conferma dalla pagina aperta sui testi in vigore. */
    private ResultActions attiva(String link, Boolean termini, Boolean misurazione) throws Exception {
        return attiva(link, termini, misurazione, TERMINI, INFORMATIVA);
    }

    private ResultActions attiva(String link, Boolean termini, Boolean misurazione, String versioneTermini,
            String versioneInformativa) throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("token", link);
        corpo.put("nuovaPassword", PASSWORD);
        if (termini != null) {
            corpo.put("accettaTermini", termini);
        }
        if (misurazione != null) {
            corpo.put("consensoMisurazione", misurazione);
        }
        if (versioneTermini != null) {
            corpo.put("versioneTermini", versioneTermini);
        }
        if (versioneInformativa != null) {
            corpo.put("versioneInformativa", versioneInformativa);
        }
        return mvc.perform(post("/api/auth/attiva/conferma").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(OperatoriDiProva.json(corpo)));
    }

    private SessioneDiProva sessione(UUID account) throws Exception {
        return new AccessoDiProva(mvc, jdbc, encoder).accedi(account);
    }

    private String stato(UUID account) {
        return jdbc.queryForObject("select stato from utenze_account where id = ?", String.class, account);
    }

    private List<List<Object>> scelte(UUID account) {
        return jdbc.query("select tipo, accettato, versione from utenze_consensi where account_id = ? order by id",
                (riga, numero) -> List.of(riga.getString("tipo"), riga.getBoolean("accettato"),
                        riga.getString("versione")), account);
    }
}
