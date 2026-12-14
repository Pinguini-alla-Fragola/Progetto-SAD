package it.unina.picus.rendicontazioneremota.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Scritture sospese sul percorso locale, come durante il travaso dei dati: invii, rettifiche e regole ricevono 503
 * prima di arrivare ai controller, le letture continuano, i controlli di accesso vengono prima e il registro annota
 * l'esito.
 */
@IntegrazionePostgresql
@TestPropertySource(properties = "picus.rendicontazione.scritture-sospese=true")
@DisplayName("Scritture del monitoraggio sospese durante il travaso dei dati")
class ScrittureSospeseIntegrazioneTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private UUID banco;
    private UUID operatore;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco");
        operatore = dati.operatore("Marco Esposito", "INTERNO_BANCO", "napoli", false);
    }

    @AfterEach
    void pulisci() {
        dati.svuota();
    }

    @Test
    @DisplayName("Invio, rettifica e regole ricevono 503 con Retry-After 60 e nessuna scheda viene scritta")
    void scrittureSospese() throws Exception {
        mvc.perform(post("/api/monitoraggio/schede").with(user(operatore.toString()).roles("OPERATORE")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.messaggio").value(ScrittureSospese.MESSAGGIO));
        mvc.perform(put("/api/monitoraggio/schede/" + UUID.randomUUID())
                        .with(user(operatore.toString()).roles("OPERATORE")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(put("/api/monitoraggio/configurazione-opt").with(user(banco.toString()).roles("BANCO"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"correzioniAbilitate\": true, \"versioneRecord\": 0}"))
                .andExpect(status().isServiceUnavailable());

        assertThat(jdbc.queryForObject("select count(*) from monitoraggio_schede", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select correzioni_abilitate from monitoraggio_finestre_rettifica"
                + " where tipo = 'OPT'", Boolean.class)).isFalse();
        assertThat(jdbc.queryForList("select esito from registro_operazioni where operazione = 'SCHEDA_INVIO'",
                String.class)).containsExactly("ERRORE");
    }

    @Test
    @DisplayName("Le letture continuano e i controlli di accesso vengono prima della sospensione")
    void lettureEAccessi() throws Exception {
        mvc.perform(get("/api/monitoraggio/schede/modulo").with(user(operatore.toString()).roles("OPERATORE")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/monitoraggio/trimestri").with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk());
        mvc.perform(post("/api/monitoraggio/schede").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/monitoraggio/schede").with(user(operatore.toString()).roles("OPERATORE"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }
}
