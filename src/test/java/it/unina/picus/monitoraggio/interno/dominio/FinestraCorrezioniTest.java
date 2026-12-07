package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Le correzioni dei conteggi e delle schede già inviati seguono le regole fissate dal Banco. */
@Tag("unit")
@DisplayName("Finestra delle correzioni dei conteggi e delle schede")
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

    @Test
    @DisplayName("Lo stato distingue finestra chiusa, aperta e scaduta; la scadenza è ancora dentro la finestra")
    void stato() {
        assertThat(new FinestraCorrezioni(false, null).stato(SCADENZA)).isEqualTo(FinestraCorrezioni.Stato.CHIUSA);
        assertThat(new FinestraCorrezioni(false, SCADENZA).stato(SCADENZA.minusSeconds(60)))
                .as("con le rettifiche disattivate la scadenza non conta").isEqualTo(FinestraCorrezioni.Stato.CHIUSA);
        assertThat(new FinestraCorrezioni(true, null).stato(SCADENZA)).isEqualTo(FinestraCorrezioni.Stato.APERTA);
        assertThat(new FinestraCorrezioni(true, SCADENZA).stato(SCADENZA)).isEqualTo(FinestraCorrezioni.Stato.APERTA);
        assertThat(new FinestraCorrezioni(true, SCADENZA).stato(SCADENZA.plusMillis(1)))
                .isEqualTo(FinestraCorrezioni.Stato.SCADUTA);
    }

    @Test
    @DisplayName("Le schede degli operatori hanno messaggi propri per finestra chiusa e scaduta")
    void rifiutiDelleSchede() {
        assertThatThrownBy(() -> new FinestraCorrezioni(false, null).verifica(SCADENZA, FinestraCorrezioni.SCHEDE))
                .isInstanceOf(ConflittoMonitoraggioException.class)
                .hasMessage("Il Banco ha chiuso le rettifiche delle schede: la scheda inviata resta com'era.");
        assertThatThrownBy(() -> new FinestraCorrezioni(true, SCADENZA)
                .verifica(SCADENZA.plusSeconds(1), FinestraCorrezioni.SCHEDE))
                .isInstanceOf(ConflittoMonitoraggioException.class)
                .hasMessage("Il termine fissato dal Banco per rettificare le schede è scaduto: la scheda inviata resta"
                        + " com'era.");
        assertThatCode(() -> new FinestraCorrezioni(true, SCADENZA).verifica(SCADENZA, FinestraCorrezioni.SCHEDE))
                .doesNotThrowAnyException();
    }
}
