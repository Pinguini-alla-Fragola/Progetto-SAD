package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * BUG-004 (Q-19, #66): il Banco ritira un contatto rimasto senza risposta, l'erogatore riceve un avviso e
 * una risposta tardiva viene rifiutata. La pratica resta Presa in carico e il Banco può interpellare
 * un altro erogatore; quello ritirato non è più tra i candidati della pratica.
 */
@IntegrazionePostgresql
@DisplayName("BUG-004 · Ritiro di un contatto in attesa via HTTP su PostgreSQL")
class RitiroContattiIntegrazioneTest {

    private static final String BANCO = "BANCO";
    private static final String OPT = "OPT";
    private static final String OPERATORE = "OPERATORE";
    private static final String STESSO_COMUNE = "STESSO_COMUNE";
    private static final String COMUNE_LIMITROFO = "COMUNE_LIMITROFO";
    private static final Instant INVIO = Instant.parse("2026-11-10T09:00:00Z");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private UUID banco;
    private UUID titolare;
    private UUID optLocale;
    private UUID optLimitrofa;
    private UUID operatore;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        banco = dati.banco("Banco di coordinamento");
        titolare = dati.opt("OPT titolare", "napoli");
        optLocale = dati.opt("OPT locale", "napoli");
        dati.offerta(optLocale, m01);
        optLimitrofa = dati.opt("OPT limitrofa", "portici");
        dati.offerta(optLimitrofa, m01);
        operatore = dati.operatore("Operatore interno", "INTERNO_BANCO", "napoli", false, m01);
    }

    @Test
    @DisplayName("il Banco ritira il contatto in attesa, l'erogatore è avvisato e si interpella un altro erogatore")
    void ritiroEInterpelloSuccessivo() throws Exception {
        UUID richiesta = presaInCarico();
        UUID contatto = contattoCreato(richiesta, operatore, STESSO_COMUNE);

        ritira(banco, BANCO, richiesta, contatto).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(contatto.toString()))
                .andExpect(jsonPath("$.esito").value("RITIRATO"));

        assertThat(dati.esitoContatto(contatto)).isEqualTo("RITIRATO");
        assertThat(dati.stato(richiesta)).isEqualTo("PRESA_IN_CARICO");
        assertThat(avvisiRitiro(richiesta)).containsExactly(contatto + "|" + operatore);
        mvc.perform(get("/api/avvisi").with(come(operatore, OPERATORE))).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.tipo == 'CONTATTO_RITIRATO')].contattoId").value(contatto.toString()));
        UUID successivo = contattoCreato(richiesta, optLocale, STESSO_COMUNE);
        assertThat(dati.contattiInAttesa(richiesta)).isEqualTo(1);
        assertThat(dati.esitoContatto(successivo)).isEqualTo("IN_ATTESA");
    }

    @Test
    @DisplayName("un secondo ritiro restituisce il contatto già ritirato senza un nuovo avviso")
    void ritiroRipetuto() throws Exception {
        UUID richiesta = presaInCarico();
        UUID contatto = contattoCreato(richiesta, operatore, STESSO_COMUNE);
        ritira(banco, BANCO, richiesta, contatto).andExpect(status().isOk());

        ritira(banco, BANCO, richiesta, contatto).andExpect(status().isOk())
                .andExpect(jsonPath("$.esito").value("RITIRATO"));

        assertThat(avvisiRitiro(richiesta)).hasSize(1);
    }

    @Test
    @DisplayName("la risposta arrivata dopo il ritiro riceve 409, non cambia l'esito e lascia un solo avviso di ritardo")
    void rispostaTardiva() throws Exception {
        UUID richiesta = presaInCarico();
        UUID contatto = contattoCreato(richiesta, operatore, STESSO_COMUNE);
        ritira(banco, BANCO, richiesta, contatto).andExpect(status().isOk());

        risposta(operatore, OPERATORE, contatto, true).andExpect(status().isConflict())
                .andExpect(jsonPath("$.codice").value("CONFLICT"));
        risposta(operatore, OPERATORE, contatto, false).andExpect(status().isConflict());

        assertThat(dati.esitoContatto(contatto)).isEqualTo("RITIRATO");
        assertThat(avvisi(richiesta, "RISPOSTA_TARDIVA")).as("un solo avviso anche dopo il ritento")
                .containsExactly(contatto + "|" + operatore);
        mvc.perform(get("/api/avvisi").with(come(operatore, OPERATORE))).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.tipo == 'RISPOSTA_TARDIVA')].contattoId").value(contatto.toString()));
        mvc.perform(get("/api/contatti-disponibilita/{id}", contatto).with(come(operatore, OPERATORE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contatto.esito").value("RITIRATO"))
                .andExpect(jsonPath("$.rispondibile").value(false));
    }

    @Test
    @DisplayName("dopo il ritiro e l'annullamento la risposta riceve 409 e l'avviso di ritardo")
    void rispostaTardivaAPraticaChiusa() throws Exception {
        UUID richiesta = presaInCarico();
        UUID contatto = contattoCreato(richiesta, optLocale, STESSO_COMUNE);
        ritira(banco, BANCO, richiesta, contatto).andExpect(status().isOk());
        mvc.perform(post("/api/richieste/{id}/annullamento", richiesta).with(come(banco, BANCO)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Motivo sintetico\"}"))
                .andExpect(status().isOk());

        risposta(optLocale, OPT, contatto, true).andExpect(status().isConflict());

        assertThat(dati.stato(richiesta)).isEqualTo("ANNULLATA");
        assertThat(dati.esitoContatto(contatto)).isEqualTo("RITIRATO");
        assertThat(avvisi(richiesta, "RISPOSTA_TARDIVA")).containsExactly(contatto + "|" + optLocale);
    }

    @Test
    @DisplayName("l'erogatore ritirato esce dai candidati e non si può interpellare né assegnare di nuovo")
    void erogatoreRitiratoEscluso() throws Exception {
        UUID richiesta = presaInCarico();
        UUID disponibile = contattoCreato(richiesta, optLocale, STESSO_COMUNE);
        risposta(optLocale, OPT, disponibile, true).andExpect(status().isOk());
        UUID contatto = contattoCreato(richiesta, optLocale, STESSO_COMUNE);
        ritira(banco, BANCO, richiesta, contatto).andExpect(status().isOk());

        assertThat(candidati(richiesta)).contains(operatore.toString(), optLimitrofa.toString())
                .doesNotContain(optLocale.toString());
        interpella(banco, BANCO, richiesta, optLocale, STESSO_COMUNE).andExpect(status().isConflict());
        assegna(disponibile).andExpect(status().isConflict());
        assertThat(dati.erogatoreAssegnato(richiesta)).isNull();
    }

    @Test
    @DisplayName("con l'erogatore ritirato escluso, per il rifiuto basta il diniego degli altri candidati")
    void rifiutoDopoIlRitiro() throws Exception {
        UUID richiesta = presaInCarico();
        UUID contatto = contattoCreato(richiesta, operatore, STESSO_COMUNE);
        ritira(banco, BANCO, richiesta, contatto).andExpect(status().isOk());
        declina(richiesta, optLocale, STESSO_COMUNE);
        declina(richiesta, optLimitrofa, COMUNE_LIMITROFO);

        mvc.perform(post("/api/richieste/{id}/rifiuta", richiesta).with(come(banco, BANCO)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("RIFIUTATA"));
    }

    @Test
    @DisplayName("un contatto con risposta non si ritira")
    void contattoConRisposta() throws Exception {
        UUID richiesta = presaInCarico();
        UUID contatto = contattoCreato(richiesta, optLocale, STESSO_COMUNE);
        risposta(optLocale, OPT, contatto, false).andExpect(status().isOk());

        ritira(banco, BANCO, richiesta, contatto).andExpect(status().isConflict());

        assertThat(dati.esitoContatto(contatto)).isEqualTo("NON_DISPONIBILE");
        assertThat(avvisiRitiro(richiesta)).isEmpty();
    }

    @Test
    @DisplayName("solo il Banco ritira, e solo un contatto della pratica indicata")
    void accessoERiferimenti() throws Exception {
        UUID richiesta = presaInCarico();
        UUID altra = presaInCarico();
        UUID contatto = contattoCreato(richiesta, operatore, STESSO_COMUNE);

        ritira(titolare, OPT, richiesta, contatto).andExpect(status().isForbidden());
        ritira(operatore, OPERATORE, richiesta, contatto).andExpect(status().isForbidden());
        ritira(banco, BANCO, altra, contatto).andExpect(status().isNotFound());
        ritira(banco, BANCO, richiesta, UUID.randomUUID()).andExpect(status().isNotFound());

        assertThat(dati.esitoContatto(contatto)).isEqualTo("IN_ATTESA");
        assertThat(avvisiRitiro(richiesta)).isEmpty();
    }

    @ParameterizedTest(name = "corpo {0}")
    @ValueSource(strings = {"{\"motivo\":\"x\"}", "{\"motivo\":\"x\",\"motivo\":\"y\"}", "{}{}"})
    @DisplayName("il comando non accetta campi, chiavi ripetute o altro contenuto nel corpo")
    void corpoNonVuoto(String corpo) throws Exception {
        UUID richiesta = presaInCarico();
        UUID contatto = contattoCreato(richiesta, operatore, STESSO_COMUNE);

        mvc.perform(post("/api/richieste/{id}/contatti/{contatto}/ritiro", richiesta, contatto)
                        .with(come(banco, BANCO)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isBadRequest());

        assertThat(dati.esitoContatto(contatto)).isEqualTo("IN_ATTESA");
        assertThat(avvisiRitiro(richiesta)).isEmpty();
    }

    @Test
    @DisplayName("il comando accetta un oggetto JSON vuoto come l'assenza del corpo")
    void corpoVuoto() throws Exception {
        UUID richiesta = presaInCarico();
        UUID contatto = contattoCreato(richiesta, operatore, STESSO_COMUNE);

        mvc.perform(post("/api/richieste/{id}/contatti/{contatto}/ritiro", richiesta, contatto)
                        .with(come(banco, BANCO)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.esito").value("RITIRATO"));

        assertThat(dati.esitoContatto(contatto)).isEqualTo("RITIRATO");
    }

    @Test
    @DisplayName("il dettaglio propone il ritiro al Banco solo mentre la pratica è Presa in carico")
    void azioneNelDettaglio() throws Exception {
        UUID richiesta = presaInCarico();

        mvc.perform(get("/richieste/{id}", richiesta).with(come(banco, BANCO))).andExpect(status().isOk())
                .andExpect(content().string(containsString("RITIRA_CONTATTO")));
        mvc.perform(get("/richieste/{id}", richiesta).with(come(titolare, OPT))).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("RITIRA_CONTATTO"))));
        jdbc.update("update richieste set stato = 'RIFIUTATA' where id = ?", richiesta);
        mvc.perform(get("/richieste/{id}", richiesta).with(come(banco, BANCO))).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("RITIRA_CONTATTO"))));
    }

    private UUID presaInCarico() {
        return dati.richiesta(titolare, m01, "napoli", "PRESA_IN_CARICO", INVIO);
    }

    private List<String> candidati(UUID richiesta) throws Exception {
        String corpo = mvc.perform(get("/api/richieste/{id}/candidati", richiesta).with(come(banco, BANCO)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(corpo, "$[*].erogatore.accountId");
    }

    /** Avvisi di ritiro come {@code contatto|destinatario}. */
    private List<String> avvisiRitiro(UUID richiesta) {
        return avvisi(richiesta, "CONTATTO_RITIRATO");
    }

    /** Avvisi di un tipo come {@code contatto|destinatario}. */
    private List<String> avvisi(UUID richiesta, String tipo) {
        return jdbc.query("""
                select contatto_id, destinatario_id from comunicazioni_avvisi_operativi
                where richiesta_id = ? and tipo = ? order by registrato_il, id
                """, (rs, n) -> rs.getObject(1) + "|" + rs.getObject(2), richiesta, tipo);
    }

    private static RequestPostProcessor come(UUID account, String ruolo) {
        return user(account.toString()).roles(ruolo);
    }

    private ResultActions ritira(UUID attore, String ruolo, UUID richiesta, UUID contatto) throws Exception {
        return mvc.perform(post("/api/richieste/{id}/contatti/{contatto}/ritiro", richiesta, contatto)
                .with(come(attore, ruolo)).with(csrf()));
    }

    private ResultActions interpella(UUID attore, String ruolo, UUID richiesta, UUID erogatore, String ambito)
            throws Exception {
        return mvc.perform(post("/api/richieste/{id}/contatti", richiesta).with(come(attore, ruolo)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"erogatoreId\":\"" + erogatore + "\",\"ambito\":\"" + ambito + "\"}"));
    }

    private UUID contattoCreato(UUID richiesta, UUID erogatore, String ambito) throws Exception {
        String corpo = interpella(banco, BANCO, richiesta, erogatore, ambito).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(corpo, "$.id"));
    }

    private ResultActions risposta(UUID attore, String ruolo, UUID contatto, boolean disponibile) throws Exception {
        return mvc.perform(post("/api/contatti-disponibilita/{id}/risposta", contatto).with(come(attore, ruolo))
                .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"disponibile\": " + disponibile + "}"));
    }

    private ResultActions assegna(UUID contatto) throws Exception {
        return mvc.perform(post("/api/contatti-disponibilita/{id}/assegnazione", contatto).with(come(banco, BANCO))
                .with(csrf()));
    }

    private void declina(UUID richiesta, UUID erogatore, String ambito) throws Exception {
        UUID contatto = contattoCreato(richiesta, erogatore, ambito);
        risposta(erogatore, OPT, contatto, false).andExpect(status().isOk());
    }
}
