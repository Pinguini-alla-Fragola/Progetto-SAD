package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Le correzioni dei conteggi già registrati seguono le regole fissate dal Banco. */
@Tag("unit")
@DisplayName("Finestra delle correzioni dei conteggi")
class FinestraCorrezioniTest {

    private static final Instant SCADENZA = Instant.parse("2026-12-31T23:00:00Z");

    @Test
    @DisplayName("Correzioni abilitate senza scadenza oppure fino alla scadenza compresa")
    void correzioneAmmessa() {
        assertThatCode(() -> new FinestraCorrezioni(true, null).verifica(SCADENZA.plusSeconds(86_400)))
                .doesNotThrowAnyException();
        assertThatCode(() -> new FinestraCorrezioni(true, SCADENZA).verifica(SCADENZA)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Correzioni disattivate o scadute danno un conflitto")
    void correzioneRifiutata() {
        assertThatThrownBy(() -> new FinestraCorrezioni(false, null).verifica(SCADENZA))
                .isInstanceOf(ConflittoMonitoraggioException.class)
                .hasMessage("I conteggi per questa voce risultano già registrati e le correzioni sono disattivate"
                        + " dal Banco.");
        assertThatThrownBy(() -> new FinestraCorrezioni(true, SCADENZA).verifica(SCADENZA.plusMillis(1)))
                .isInstanceOf(ConflittoMonitoraggioException.class)
                .hasMessage("Il termine fissato dal Banco per le correzioni dei conteggi è scaduto.");
    }
}
