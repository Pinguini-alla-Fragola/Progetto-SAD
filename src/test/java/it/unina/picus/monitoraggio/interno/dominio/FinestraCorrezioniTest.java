package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Le rettifiche delle schede già inviate, di operatori e OPT, seguono le regole fissate dal Banco. */
@Tag("unit")
@DisplayName("Finestra delle rettifiche delle schede")
class FinestraCorrezioniTest {

    private static final Instant SCADENZA = Instant.parse("2026-12-31T23:00:00Z");

    @Test
    @DisplayName("Rettifiche abilitate senza scadenza oppure fino alla scadenza compresa")
    void rettificaAmmessa() {
        assertThatCode(() -> new FinestraCorrezioni(true, null).verifica(SCADENZA.plusSeconds(86_400), TipoScheda.OPT))
                .doesNotThrowAnyException();
        assertThatCode(() -> new FinestraCorrezioni(true, SCADENZA).verifica(SCADENZA, TipoScheda.OPERATORE))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Finestra chiusa o scaduta: conflitto con il messaggio della scheda di un operatore")
    void rifiutiDelleSchede() {
        assertThatThrownBy(() -> new FinestraCorrezioni(false, null).verifica(SCADENZA, TipoScheda.OPERATORE))
                .isInstanceOf(ConflittoMonitoraggioException.class)
                .hasMessage("Il Banco ha chiuso le rettifiche: la scheda inviata resta com'era.");
        assertThatThrownBy(() -> new FinestraCorrezioni(true, SCADENZA)
                .verifica(SCADENZA.plusSeconds(1), TipoScheda.OPERATORE))
                .isInstanceOf(ConflittoMonitoraggioException.class)
                .hasMessage("Il termine fissato dal Banco per le rettifiche è scaduto: la scheda inviata resta com'era.");
    }

    @Test
    @DisplayName("Per le OPT il messaggio parla dei conteggi inviati")
    void rifiutiDeiConteggi() {
        assertThatThrownBy(() -> new FinestraCorrezioni(false, null).verifica(SCADENZA, TipoScheda.OPT))
                .isInstanceOf(ConflittoMonitoraggioException.class)
                .hasMessage("Il Banco ha chiuso le rettifiche: i conteggi inviati restano com'erano.");
        assertThatThrownBy(() -> new FinestraCorrezioni(true, SCADENZA).verifica(SCADENZA.plusMillis(1), TipoScheda.OPT))
                .isInstanceOf(ConflittoMonitoraggioException.class)
                .hasMessage("Il termine fissato dal Banco per le rettifiche è scaduto: i conteggi inviati restano"
                        + " com'erano.");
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
}
