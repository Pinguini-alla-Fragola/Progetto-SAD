package it.unina.picus.aggiornamenti.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import it.unina.picus.aggiornamenti.interno.applicazione.Canale;
import it.unina.picus.aggiornamenti.interno.applicazione.Connessione;
import it.unina.picus.aggiornamenti.interno.applicazione.RegistroConnessioni;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Apertura del flusso {@code GET /api/eventi} su Tomcat reale (#440). Gli eventi partono dai thread degli invii,
 * che possono arrivare mentre la richiesta attraversa ancora i filtri: se fossero loro a mandare le intestazioni,
 * toccherebbero la risposta insieme a Spring Security, che scrive le sue all'uscita. Qui il registro non invia
 * nulla, così le intestazioni possono partire solo dal thread della richiesta. Alla fine il test chiude i flussi dal
 * server, come farebbe il registro: altrimenti lo spegnimento ordinato di Tomcat li aspetterebbe.
 */
@DisplayName("#440 Apertura del flusso: le intestazioni partono dal thread della richiesta")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.servlet.session.cookie.secure=false"
})
@Import(PostgresqlDiProva.class)
class AperturaFlussoTomcatTest {

    private static final String PASSWORD = "prova-" + UUID.randomUUID();

    @LocalServerPort
    private int porta;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @MockitoBean
    private RegistroConnessioni registro;

    private final List<Canale> canali = new CopyOnWriteArrayList<>();
    private ClientSse.Flusso flusso;

    @AfterEach
    void chiudiFlusso() {
        canali.forEach(Canale::chiudi);
        if (flusso != null) {
            flusso.close();
        }
    }

    @Test
    @DisplayName("Senza eventi il browser riceve subito le intestazioni; il commento iniziale non è un evento")
    void intestazioniPrimaDegliEventi() throws Exception {
        when(registro.apri(any(), any(), any())).thenAnswer(invocazione -> {
            canali.add(invocazione.getArgument(2));
            return Optional.of(mock(Connessione.class));
        });
        var dati = new DatiSintetici(jdbc);
        dati.svuota();
        UUID banco = dati.banco("Banco di prova");
        jdbc.update("update utenze_account set password_hash = ?", encoder.encode(PASSWORD));
        String email = jdbc.queryForObject("select email from utenze_account where id = ?", String.class, banco);
        var utente = new ClientSse(porta).accedi(email, PASSWORD);

        flusso = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> utente.apriFlusso(),
                "le intestazioni del flusso non sono partite dal thread della richiesta");

        assertThat(flusso.stato()).isEqualTo(200);
        assertThat(flusso.intestazione("Content-Type")).hasValueSatisfying(
                tipo -> assertThat(tipo).startsWith("text/event-stream"));
        assertThat(flusso.intestazione("X-Accel-Buffering")).hasValue("no");
        assertThat(flusso.nomiEntro(Duration.ofMillis(300))).isEmpty();
    }
}
