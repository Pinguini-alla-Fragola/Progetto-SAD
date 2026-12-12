package it.unina.picus.rendicontazione.utenze;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;
import it.unina.picus.rendicontazione.comune.UtenzeDiProva;
import it.unina.picus.rendicontazione.dominio.Anagrafica;
import it.unina.picus.rendicontazione.dominio.AnagraficheOperatori;
import it.unina.picus.rendicontazione.dominio.OperatoriAttivi;
import it.unina.picus.rendicontazione.dominio.UtenzeNonDisponibiliException;

/**
 * Chiamate sincrone a Utenze con Utenze simulata: risposta normale, operatore sconosciuto, risposta lenta oltre il
 * timeout di 1,5 secondi, errore e connessione interrotta, un solo nuovo tentativo e circuito che si apre.
 */
@IntegrazioneServizio
@DisplayName("Client di Utenze: timeout, un nuovo tentativo e circuito")
class UtenzeRemoteIntegrazioneTest {

    @Autowired
    private AnagraficheOperatori anagrafiche;
    @Autowired
    private OperatoriAttivi operatori;
    @Autowired
    private CircuitBreaker circuitoUtenze;
    @Autowired
    private JdbcTemplate jdbc;

    private CompilatoriDiProva dati;
    private UUID marco;

    @BeforeEach
    void prepara() {
        dati = new CompilatoriDiProva(jdbc);
        dati.svuota();
        circuitoUtenze.reset();
        marco = dati.operatore("Marco", "Esposito", "INTERNO_BANCO", "SPSMRC85M01F839K");
    }

    @AfterEach
    void ripristina() {
        dati.svuota();
        circuitoUtenze.reset();
    }

    @Test
    @DisplayName("Utenze risponde: anagrafica e operatori attivi; un operatore sconosciuto non ha anagrafica")
    void risposteNormali() {
        assertThat(anagrafiche.anagrafica(marco))
                .contains(new Anagrafica("Marco", "Esposito", "SPSMRC85M01F839K"));
        assertThat(operatori.confermati()).containsExactly(marco);

        UUID sconosciuto = UUID.randomUUID();
        assertThat(anagrafiche.anagrafica(sconosciuto)).isEmpty();
        assertThat(UtenzeDiProva.richiesteAnagrafica(sconosciuto)).as("un 404 non si ritenta").isEqualTo(1);
    }

    @Test
    @DisplayName("Utenze lenta oltre il timeout: due tentativi da 1,5 secondi, poi Utenze non disponibile")
    void lenta() {
        UtenzeDiProva.lenta(4000);
        long inizio = System.nanoTime();

        assertThatThrownBy(() -> anagrafiche.anagrafica(marco)).isInstanceOf(UtenzeNonDisponibiliException.class);

        Duration durata = Duration.ofNanos(System.nanoTime() - inizio);
        assertThat(durata).isBetween(Duration.ofMillis(2900), Duration.ofMillis(3900));
        assertThat(UtenzeDiProva.richiesteAnagrafica(marco)).isEqualTo(2);
    }

    @Test
    @DisplayName("Utenze giù o connessione interrotta: un nuovo tentativo, poi Utenze non disponibile")
    void giu() {
        UtenzeDiProva.giu();
        assertThatThrownBy(() -> anagrafiche.anagrafica(marco)).isInstanceOf(UtenzeNonDisponibiliException.class);
        assertThatThrownBy(() -> operatori.confermati()).isInstanceOf(UtenzeNonDisponibiliException.class);
        assertThat(UtenzeDiProva.richiesteAnagrafica(marco)).isEqualTo(2);
        assertThat(UtenzeDiProva.richiesteAttivi()).isEqualTo(2);

        UtenzeDiProva.riparata();
        UtenzeDiProva.connessioneInterrotta();
        assertThatThrownBy(() -> anagrafiche.anagrafica(marco)).isInstanceOf(UtenzeNonDisponibiliException.class);
    }

    @Test
    @DisplayName("Un errore isolato si supera con il nuovo tentativo")
    void erroreIsolato() {
        UtenzeDiProva.server().stubFor(get(urlPathEqualTo("/interno/compilatori/attivi")).atPriority(1)
                .inScenario("errore isolato").whenScenarioStateIs(STARTED)
                .willReturn(aResponse().withStatus(500)).willSetStateTo("ripresa"));
        UtenzeDiProva.server().stubFor(get(urlPathEqualTo("/interno/compilatori/attivi")).atPriority(1)
                .inScenario("errore isolato").whenScenarioStateIs("ripresa")
                .willReturn(okJson("{\"ruolo\":\"OPERATORE\",\"ids\":[\"%s\"],\"sequenza\":3}".formatted(marco))));

        assertThat(operatori.confermati()).containsExactly(marco);
        assertThat(UtenzeDiProva.richiesteAttivi()).isEqualTo(2);
    }

    @Test
    @DisplayName("Dopo 20 chiamate fallite il circuito si apre: le richieste falliscono subito, senza chiamare Utenze")
    void circuitoAperto() {
        UtenzeDiProva.giu();
        for (int i = 0; i < 20 && circuitoUtenze.getState() != CircuitBreaker.State.OPEN; i++) {
            assertThatThrownBy(() -> operatori.confermati()).isInstanceOf(UtenzeNonDisponibiliException.class);
        }
        assertThat(circuitoUtenze.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        int chiamate = UtenzeDiProva.richiesteAttivi();

        for (Runnable chiamata : List.<Runnable>of(() -> operatori.confermati(), () -> anagrafiche.anagrafica(marco))) {
            assertThatThrownBy(chiamata::run).isInstanceOf(CircuitoUtenzeApertoException.class)
                    .isInstanceOf(UtenzeNonDisponibiliException.class);
        }
        assertThat(UtenzeDiProva.richiesteAttivi()).isEqualTo(chiamate);
        assertThat(UtenzeDiProva.richiesteAnagrafica(marco)).isZero();
    }
}
