package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.DocumentoHtml;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Tema e aspetto dell'interfaccia con la catena di sicurezza reale e PostgreSQL: l'API legge e salva sempre la coppia
 * dell'account della sessione, rifiuta un codice fuori elenco senza salvare metà della scelta, e le pagine arrivano
 * già con tema e aspetto scelti e con il menu che li mostra selezionati.
 */
@IntegrazionePostgresql
@DisplayName("Tema e aspetto dell'interfaccia su HTTP e PostgreSQL")
class TemaAccountIntegrazioneTest {

    private static final String API = "/api/account/tema";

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

    @Test
    @DisplayName("Un account nuovo ha Pinguini alla Fragola chiaro e riceve i due elenchi, nell'ordine del menu")
    void predefiniti() throws Exception {
        accesso.accedi(dati.banco("Banco temi")).get(API)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tema").value("PINGUINI_ALLA_FRAGOLA"))
            .andExpect(jsonPath("$.aspetto").value("CHIARO"))
            .andExpect(jsonPath("$.temi[*].codice", contains("PINGUINI_ALLA_FRAGOLA", "BANCO_ALIMENTARE")))
            .andExpect(jsonPath("$.temi[*].etichetta",
                contains("Pinguini alla Fragola", "Banco Alimentare della Campania")))
            .andExpect(jsonPath("$.aspetti[*].codice", contains("CHIARO", "SCURO", "AUTOMATICO")))
            .andExpect(jsonPath("$.aspetti[*].etichetta", contains("Chiaro", "Scuro", "Automatico")));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("Ogni ruolo salva tema e aspetto insieme e li ritrova nella lettura e nel database")
    void salvaLaCoppia(RuoloUtente ruolo) throws Exception {
        UUID account = account(ruolo);
        SessioneDiProva sessione = accesso.accedi(account);

        sessione.put(API, "{\"tema\": \"BANCO_ALIMENTARE\", \"aspetto\": \"AUTOMATICO\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tema").value("BANCO_ALIMENTARE"))
            .andExpect(jsonPath("$.aspetto").value("AUTOMATICO"))
            .andExpect(jsonPath("$.temi.length()").value(2))
            .andExpect(jsonPath("$.aspetti.length()").value(3));

        sessione.get(API).andExpect(jsonPath("$.tema").value("BANCO_ALIMENTARE"))
            .andExpect(jsonPath("$.aspetto").value("AUTOMATICO"));
        assertThat(scelta(account)).containsExactly("BANCO_ALIMENTARE", "AUTOMATICO");
    }

    @Test
    @DisplayName("La scelta vale solo per l'account della sessione")
    void soloLAccountDellaSessione() throws Exception {
        UUID mio = dati.banco("Banco mio");
        UUID altro = dati.banco("Banco altro");

        accesso.accedi(mio).put(API, "{\"tema\": \"BANCO_ALIMENTARE\", \"aspetto\": \"SCURO\"}")
            .andExpect(status().isOk());

        assertThat(scelta(mio)).containsExactly("BANCO_ALIMENTARE", "SCURO");
        assertThat(scelta(altro)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
    }

    @Test
    @DisplayName("Un tema fuori elenco è rifiutato sul campo tema e l'aspetto valido non si salva da solo")
    void temaFuoriElenco() throws Exception {
        UUID account = dati.banco("Banco tema errato");

        accesso.accedi(account).put(API, "{\"tema\": \"VERDE\", \"aspetto\": \"SCURO\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.messaggio").value("Scegli uno dei temi disponibili."))
            .andExpect(jsonPath("$.campi", aMapWithSize(1)))
            .andExpect(jsonPath("$.campi.tema").value("Scegli uno dei temi disponibili."));

        assertThat(scelta(account)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
    }

    @Test
    @DisplayName("Il vecchio codice DISPOSITIVO non è più un aspetto: errore sul campo aspetto, nulla salvato")
    void aspettoFuoriElenco() throws Exception {
        UUID account = dati.banco("Banco aspetto errato");

        accesso.accedi(account).put(API, "{\"tema\": \"BANCO_ALIMENTARE\", \"aspetto\": \"DISPOSITIVO\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.messaggio").value("Scegli uno degli aspetti disponibili."))
            .andExpect(jsonPath("$.campi", aMapWithSize(1)))
            .andExpect(jsonPath("$.campi.aspetto").value("Scegli uno degli aspetti disponibili."));

        assertThat(scelta(account)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
    }

    @Test
    @DisplayName("Con entrambi i codici sbagliati l'errore indica tutti e due i campi")
    void entrambiFuoriElenco() throws Exception {
        accesso.accedi(dati.banco("Banco due errori")).put(API, "{\"tema\": \"chiaro\", \"aspetto\": \"\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.messaggio").value("Scegli un tema e un aspetto fra quelli disponibili."))
            .andExpect(jsonPath("$.campi.tema").value("Scegli uno dei temi disponibili."))
            .andExpect(jsonPath("$.campi.aspetto").value("Scegli uno degli aspetti disponibili."));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "{\"tema\": \"BANCO_ALIMENTARE\"}",
        "{\"aspetto\": \"SCURO\"}",
        "{\"tema\": \"BANCO_ALIMENTARE\", \"aspetto\": \"SCURO\", \"account\": \"altro\"}",
        "{\"tema\": 1, \"aspetto\": \"SCURO\"}",
        "{\"tema\": \"BANCO_ALIMENTARE\", \"aspetto\": true}",
        "{\"tema\": null, \"aspetto\": null}",
        "[\"BANCO_ALIMENTARE\", \"SCURO\"]",
        "\"BANCO_ALIMENTARE\""})
    @DisplayName("Un corpo incompleto, con campi in più, di tipo sbagliato o non oggetto non cambia nulla")
    void corpoNonValido(String corpo) throws Exception {
        UUID account = dati.banco("Banco corpo errato");

        accesso.accedi(account).put(API, corpo)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.messaggio").isNotEmpty());

        assertThat(scelta(account)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
    }

    @Test
    @DisplayName("Senza sessione l'API non risponde e non salva nulla")
    void senzaSessione() throws Exception {
        mvc.perform(get(API).accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
        SessioneDiProva.anonima(mvc).put(API, "{\"tema\": \"BANCO_ALIMENTARE\", \"aspetto\": \"SCURO\"}")
            .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("La dashboard arriva con tema e aspetto su <html> e il menu li mostra selezionati")
    void paginaConLaScelta(RuoloUtente ruolo) throws Exception {
        SessioneDiProva sessione = accesso.accedi(account(ruolo));
        sessione.put(API, "{\"tema\": \"BANCO_ALIMENTARE\", \"aspetto\": \"SCURO\"}").andExpect(status().isOk());

        String html = sessione.get("/" + ruolo.name().toLowerCase(Locale.ROOT) + "/dashboard")
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("data-tema=\"BANCO_ALIMENTARE\"")))
            .andExpect(content().string(containsString("data-aspetto=\"SCURO\"")))
            .andReturn().getResponse().getContentAsString();

        DocumentoHtml pagina = DocumentoHtml.di(html);
        assertThat(selezionati(pagina, "tema-interfaccia")).containsExactly("BANCO_ALIMENTARE");
        assertThat(selezionati(pagina, "aspetto-interfaccia")).containsExactly("SCURO");
        assertThat(pagina.conClasse("menu-account-tema")).extracting(DocumentoHtml::testo)
            .containsExactly("Pinguini alla Fragola", "Banco Alimentare della Campania");
        assertThat(pagina.conClasse("menu-account-aspetto")).extracting(DocumentoHtml::testo)
            .containsExactly("Chiaro", "Scuro", "Automatico");
    }

    @Test
    @DisplayName("Le pagine prima dell'accesso restano senza tema: valgono i colori predefiniti")
    void paginaDiAccesso() throws Exception {
        mvc.perform(get("/login").accept(MediaType.TEXT_HTML))
            .andExpect(status().isOk())
            .andExpect(content().string(not(containsString("data-tema="))))
            .andExpect(content().string(not(containsString("data-aspetto="))));
    }

    private UUID account(RuoloUtente ruolo) {
        return switch (ruolo) {
            case BANCO -> dati.banco("Banco temi");
            case OPT -> dati.opt("OPT temi", "napoli");
            case OPERATORE -> dati.operatore("Operatore temi", "INTERNO_BANCO", "napoli", false, dati.misura("M01"));
        };
    }

    private List<String> scelta(UUID account) {
        return jdbc.queryForObject("select tema, aspetto from utenze_account where id = ?",
            (riga, n) -> List.of(riga.getString("tema"), riga.getString("aspetto")), account);
    }

    private static List<String> selezionati(DocumentoHtml pagina, String nome) {
        return pagina.tutti("input").stream()
            .filter(campo -> nome.equals(campo.getAttributeValue("name")))
            .filter(campo -> campo.hasAttribute("checked"))
            .map(campo -> campo.getAttributeValue("value"))
            .toList();
    }
}
