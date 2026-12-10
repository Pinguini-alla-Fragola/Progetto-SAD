package it.unina.picus.registro.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.PeriodoDiConservazione;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Test di integrazione della #376 sulla cancellazione automatica dopo il periodo di conservazione (story #373,
 * criterio 7), con il componente pianificato, l'orologio e il periodo configurati dall'applicazione e PostgreSQL 17.
 *
 * Il periodo è quello configurato nel contesto (6 mesi in modo predefinito). Le voci si scrivono a ridosso del
 * limite calcolato al momento del test, con un margine di un'ora che rende il risultato indipendente dalla durata
 * dell'esecuzione. Il caso con più di un lotto verifica che la pulizia continui finché restano voci scadute.
 */
@IntegrazionePostgresql
@Tag("task-376")
@DisplayName("#376 Cancellazione automatica delle voci scadute su PostgreSQL")
class ConservazioneRegistroIntegrazioneTest {

    @Autowired
    private ConservazioneRegistro conservazione;
    @Autowired
    private RegistroOperazioni registro;
    @Autowired
    private PeriodoDiConservazione periodo;
    /** Orologio dell'applicazione (ConfigurazioneTempo), non quelli di prova di altre suite. */
    @Autowired
    @Qualifier("clock")
    private Clock clock;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void svuotaPrima() {
        jdbc.update("delete from registro_operazioni");
    }

    @AfterEach
    void svuotaDopo() {
        jdbc.update("delete from registro_operazioni");
    }

    private void scrivi(Instant istante, String operazione) {
        registro.registra(new VoceRegistro(istante, operazione, EsitoOperazione.RIUSCITA, null, null, "127.0.0.1",
            null));
    }

    private List<String> operazioniRimaste() {
        return jdbc.queryForList("select operazione from registro_operazioni order by istante", String.class);
    }

    @Test
    @DisplayName("Senza PICUS_REGISTRO_CONSERVAZIONE_MESI il periodo predefinito è di sei mesi")
    void periodoPredefinito() {
        // Unico test sul valore predefinito: con la variabile impostata in locale (docker-compose.yml) non si esegue.
        assumeTrue(System.getenv("PICUS_REGISTRO_CONSERVAZIONE_MESI") == null,
            "PICUS_REGISTRO_CONSERVAZIONE_MESI impostata: il periodo non è quello predefinito");
        assertThat(periodo.mesi()).isEqualTo(6);
    }

    @Test
    @DisplayName("Le voci più vecchie del periodo si eliminano, quelle ancora nel periodo restano")
    void eliminaSoloLeScadute() {
        Instant limite = periodo.limite(clock.instant());
        scrivi(limite.minus(400, ChronoUnit.DAYS), "SCADUTA_DA_TEMPO");
        scrivi(limite.minus(1, ChronoUnit.HOURS), "APPENA_SCADUTA");
        scrivi(limite.plus(1, ChronoUnit.HOURS), "ANCORA_VALIDA");
        scrivi(clock.instant(), "DI_OGGI");

        conservazione.eliminaVociScadute();

        assertThat(operazioniRimaste()).containsExactly("ANCORA_VALIDA", "DI_OGGI");
    }

    @Test
    @DisplayName("Senza voci scadute non si elimina nulla")
    void nienteDaEliminare() {
        scrivi(clock.instant().minus(1, ChronoUnit.DAYS), "DI_IERI");

        conservazione.eliminaVociScadute();

        assertThat(operazioniRimaste()).containsExactly("DI_IERI");
    }

    @Test
    @DisplayName("Con più di un lotto di voci scadute la pulizia continua fino all'ultima")
    void piuDiUnLotto() {
        Instant scadute = periodo.limite(clock.instant()).minus(30, ChronoUnit.DAYS);
        int quante = ConservazioneRegistro.LOTTO + 7;
        jdbc.update("""
                insert into registro_operazioni (istante, operazione, esito)
                select cast(? as timestamptz) - make_interval(secs => n), 'SCADUTA', 'RIUSCITA'
                  from generate_series(1, ?) as n
                """, Timestamp.from(scadute), quante);
        scrivi(clock.instant(), "DI_OGGI");
        assertThat(jdbc.queryForObject("select count(*) from registro_operazioni", Long.class))
            .isEqualTo(quante + 1L);

        conservazione.eliminaVociScadute();

        assertThat(operazioniRimaste()).containsExactly("DI_OGGI");
    }
}
