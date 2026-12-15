package it.unina.picus.agenti.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Impostazioni del Banco sugli assistenti AI: interruttori per ruolo con la revisione, domini ammessi e voci nel
 * registro. Sono solo del Banco.
 */
@IntegrazionePostgresql
@DisplayName("Assistenti AI: impostazioni del Banco")
@Tag("task-603")
class ImpostazioniAssistentiPostgresTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private UUID bancoId;
    private SessioneDiProva banco;

    @BeforeEach
    void prepara() throws Exception {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        bancoId = dati.banco("Banco di prova");
        banco = accesso.accedi(bancoId);
    }

    @Test
    @DisplayName("Gli assistenti nascono spenti per tutti i ruoli e nessun dominio è ammesso")
    void statoIniziale() throws Exception {
        for (String ruolo : List.of("BANCO", "OPT", "OPERATORE")) {
            banco.get("/api/assistenti/impostazioni/ruoli/{r}", ruolo)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.attivi").value(false))
                    .andExpect(jsonPath("$.versioneRecord").value(0))
                    .andExpect(jsonPath("$.aggiornataIl").isEmpty());
        }
        banco.get("/api/assistenti/impostazioni/domini")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("Un interruttore cambiato da un altro utente del Banco dopo la lettura dà 409")
    void revisioneSuperata() throws Exception {
        banco.put("/api/assistenti/impostazioni/ruoli/OPERATORE", "{\"attivi\": true, \"versioneRecord\": 0}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attivi").value(true))
                .andExpect(jsonPath("$.versioneRecord").value(1))
                .andExpect(jsonPath("$.aggiornataIl").isNotEmpty());

        banco.put("/api/assistenti/impostazioni/ruoli/OPERATORE", "{\"attivi\": false, \"versioneRecord\": 0}")
                .andExpect(status().isConflict());
        banco.put("/api/assistenti/impostazioni/ruoli/OPERATORE", "{\"attivi\": true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.versioneRecord").isNotEmpty());
        banco.put("/api/assistenti/impostazioni/ruoli/OPERATORE",
                        "{\"attivi\": true, \"versioneRecord\": 1, \"altro\": 1}")
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select attivi from agenti_ruoli where ruolo = 'OPERATORE'", Boolean.class))
                .isTrue();
    }

    @Test
    @DisplayName("Un dominio si scrive in forma canonica; indirizzi IP e nomi locali sono rifiutati")
    void domini() throws Exception {
        banco.post("/api/assistenti/impostazioni/domini", "{\"dominio\": \" https://Assistente.Example/ \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].host").value("assistente.example"));
        banco.post("/api/assistenti/impostazioni/domini", "{\"dominio\": \"assistente.example\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        for (String nonValido : List.of("192.168.1.10", "server.local", "localhost", "a.example:8443", "")) {
            banco.post("/api/assistenti/impostazioni/domini", "{\"dominio\": \"" + nonValido + "\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.dominio").isNotEmpty());
        }

        banco.delete("/api/assistenti/impostazioni/domini/{h}", "assistente.example")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("Ogni modifica finisce nel registro delle operazioni del Banco")
    void registro() throws Exception {
        banco.put("/api/assistenti/impostazioni/ruoli/OPT", "{\"attivi\": true, \"versioneRecord\": 0}")
                .andExpect(status().isOk());
        banco.post("/api/assistenti/impostazioni/domini", "{\"dominio\": \"assistente.example\"}")
                .andExpect(status().isOk());
        banco.delete("/api/assistenti/impostazioni/domini/{h}", "assistente.example").andExpect(status().isOk());

        assertThat(jdbc.queryForList("""
                select operazione from registro_operazioni
                where account_id = ? and operazione like 'IMPOSTAZIONI_ASSISTENTI%' order by id
                """, String.class, bancoId)).containsExactly("IMPOSTAZIONI_ASSISTENTI_RUOLO",
                "IMPOSTAZIONI_ASSISTENTI_DOMINIO", "IMPOSTAZIONI_ASSISTENTI_DOMINIO_RIMOSSO");
    }

    @Test
    @DisplayName("OPT e operatori non leggono né cambiano le impostazioni degli assistenti")
    void soloIlBanco() throws Exception {
        SessioneDiProva opt = accesso.accedi(dati.opt("OPT di prova", "napoli"));

        opt.get("/api/assistenti/impostazioni/ruoli/OPT").andExpect(status().isForbidden());
        opt.put("/api/assistenti/impostazioni/ruoli/OPT", "{\"attivi\": true, \"versioneRecord\": 0}")
                .andExpect(status().isForbidden());
        opt.post("/api/assistenti/impostazioni/domini", "{\"dominio\": \"assistente.example\"}")
                .andExpect(status().isForbidden());
        opt.get("/api/assistenti/collegamenti").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select attivi from agenti_ruoli where ruolo = 'OPT'", Boolean.class))
                .isFalse();
    }
}
