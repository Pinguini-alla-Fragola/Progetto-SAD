package it.unina.picus.comunicazioni;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Gli avvisi email partono al commit di chi li accoda. Il controllo periodico è spostato a un'ora, così il test
 * fallisce se la spedizione aspetta il controllo invece di partire dopo l'invio, la ripetizione o il promemoria del
 * Banco.
 */
@IntegrazionePostgresql
@TestPropertySource(properties = "picus.comunicazioni.avvisi-email.intervallo=PT1H")
@DisplayName("Avvisi email spediti al commit, senza attendere il controllo periodico")
class AvvisiEmailDopoIlCommitTest {

    private static final Duration ENTRO = Duration.ofSeconds(3);

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;

    private SessioneDiProva banco;

    @BeforeEach
    void prepara() throws Exception {
        var dati = new DatiSintetici(jdbc);
        dati.svuota();
        dati.opt("OPT destinataria", "napoli");
        dati.opt("Seconda OPT destinataria", "napoli");
        banco = new AccessoDiProva(mvc, jdbc, encoder).accedi(dati.banco("Banco di prova"));
    }

    @Test
    @DisplayName("Dopo l'invio della comunicazione gli avvisi lasciano la coda entro pochi secondi")
    void partonoDopoLInvio() throws Exception {
        UUID comunicazione = invia();

        await().atMost(ENTRO).untilAsserted(() -> assertThat(stati(comunicazione)).containsOnly("SIMULATO"));
        assertThat(stati(comunicazione)).hasSize(2);
    }

    @Test
    @DisplayName("Dopo la ripetizione chiesta dal Banco gli avvisi non riusciti ripartono subito")
    void ripartonoDopoLaRipetizione() throws Exception {
        UUID comunicazione = invia();
        await().atMost(ENTRO).untilAsserted(() -> assertThat(stati(comunicazione)).containsOnly("SIMULATO"));
        jdbc.update("update comunicazioni_avvisi_email set stato = 'NON_RIUSCITO', tentativi = 5 "
                + "where comunicazione_id = ?", comunicazione);

        banco.post("/api/comunicazioni/{id}/avvisi-email/ripetizione", null, comunicazione)
                .andExpect(status().isOk());

        await().atMost(ENTRO).untilAsserted(() -> assertThat(stati(comunicazione)).containsOnly("SIMULATO"));
    }

    @Test
    @DisplayName("Dopo il promemoria del Banco le email di chi non ha confermato ripartono subito")
    void ripartonoDopoIlPromemoria() throws Exception {
        UUID comunicazione = invia();
        await().atMost(ENTRO).untilAsserted(() -> assertThat(stati(comunicazione)).containsOnly("SIMULATO"));
        jdbc.update("update comunicazioni_avvisi_email set stato = 'NON_RIUSCITO', tentativi = 5 "
                + "where comunicazione_id = ?", comunicazione);

        banco.post("/api/comunicazioni/{id}/sollecito", null, comunicazione).andExpect(status().isOk());

        await().atMost(ENTRO).untilAsserted(() -> assertThat(stati(comunicazione)).containsOnly("SIMULATO"));
    }

    private UUID invia() throws Exception {
        String inviata = banco.post("/api/comunicazioni", """
                {"titolo": "Titolo di prova", "contenuto": "Contenuto di prova", "destinatariTipo": "TUTTE_LE_OPT"}
                """).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return UUID.fromString(JsonPath.read(inviata, "$.id"));
    }

    private List<String> stati(UUID comunicazione) {
        return jdbc.queryForList("select stato from comunicazioni_avvisi_email where comunicazione_id = ?",
                String.class, comunicazione);
    }
}
