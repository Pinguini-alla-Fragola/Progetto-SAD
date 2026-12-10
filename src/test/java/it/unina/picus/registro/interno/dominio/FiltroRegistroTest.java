package it.unina.picus.registro.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di unità della #376 sui criteri di consultazione del registro (story #373, criterio 5).
 *
 * Tabella decisionale sul metodo impossibile: periodo vuoto o rovesciato, insieme di operazioni vuoto, insieme di
 * esiti vuoto. Ogni criterio a null non filtra.
 */
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Criteri di consultazione del registro")
class FiltroRegistroTest {

    private static final Instant INIZIO = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant FINE = Instant.parse("2026-12-02T00:00:00Z");

    @Test
    @DisplayName("Senza criteri si legge tutto il registro")
    void tutto() {
        assertThat(FiltroRegistro.TUTTO.impossibile()).isFalse();
        assertThat(FiltroRegistro.TUTTO.dal()).isNull();
        assertThat(FiltroRegistro.TUTTO.al()).isNull();
        assertThat(FiltroRegistro.TUTTO.operazioni()).isNull();
        assertThat(FiltroRegistro.TUTTO.esiti()).isNull();
        assertThat(FiltroRegistro.TUTTO.ruolo()).isNull();
        assertThat(FiltroRegistro.TUTTO.accountId()).isNull();
    }

    @Test
    @DisplayName("Un periodo con l'inizio prima della fine è possibile; uguale o rovesciato non trova nulla")
    void periodo() {
        assertThat(new FiltroRegistro(INIZIO, FINE, null, null, null, null).impossibile()).isFalse();
        assertThat(new FiltroRegistro(INIZIO, INIZIO, null, null, null, null).impossibile()).isTrue();
        assertThat(new FiltroRegistro(FINE, INIZIO, null, null, null, null).impossibile()).isTrue();
        assertThat(new FiltroRegistro(INIZIO, INIZIO.plusNanos(1), null, null, null, null).impossibile()).isFalse();
    }

    @Test
    @DisplayName("Un periodo aperto da un solo lato è sempre possibile")
    void periodoAperto() {
        assertThat(new FiltroRegistro(INIZIO, null, null, null, null, null).impossibile()).isFalse();
        assertThat(new FiltroRegistro(null, FINE, null, null, null, null).impossibile()).isFalse();
    }

    @Test
    @DisplayName("Un insieme vuoto di operazioni o di esiti non trova nulla; null non filtra")
    void insiemiVuoti() {
        assertThat(new FiltroRegistro(null, null, Set.of(), null, null, null).impossibile()).isTrue();
        assertThat(new FiltroRegistro(null, null, null, Set.of(), null, null).impossibile()).isTrue();
        assertThat(new FiltroRegistro(null, null, Set.of("ACCESSO"), EnumSet.of(EsitoOperazione.NEGATA),
                RuoloUtente.OPT, null).impossibile()).isFalse();
    }

    @Test
    @DisplayName("Gli insiemi sono copiati: cambiare quello passato non cambia i criteri, e i criteri non si cambiano")
    void copiaDifensiva() {
        Set<String> operazioni = new HashSet<>(Set.of("ACCESSO"));
        Set<EsitoOperazione> esiti = EnumSet.of(EsitoOperazione.NEGATA);
        FiltroRegistro filtro = new FiltroRegistro(null, null, operazioni, esiti, null, null);

        operazioni.add("USCITA");
        esiti.add(EsitoOperazione.RIUSCITA);

        assertThat(filtro.operazioni()).containsExactly("ACCESSO");
        assertThat(filtro.esiti()).containsExactly(EsitoOperazione.NEGATA);
        assertThatThrownBy(() -> filtro.operazioni().add("USCITA")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> filtro.esiti().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
}