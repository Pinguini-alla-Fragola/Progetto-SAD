package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.monitoraggio.interno.dominio.FinestraCorrezioni.Stato;

/** Le rettifiche delle schede già inviate, di operatori e OPT, seguono le regole fissate dal Banco. */
@Tag("unit")
@DisplayName("Finestra delle rettifiche delle schede")
class FinestraCorrezioniTest {

    private static final Instant SCADENZA = Instant.parse("2026-12-31T23:00:00Z");
    private static final long UN_GIORNO_IN_SECONDI = 86_400;
    private static final String CHIUSE_SCHEDA = "Il Banco ha chiuso le rettifiche: la scheda inviata resta com'era.";
    private static final String SCADUTE_SCHEDA =
            "Il termine fissato dal Banco per le rettifiche è scaduto: la scheda inviata resta com'era.";
    private static final String CHIUSE_CONTEGGI =
            "Il Banco ha chiuso le rettifiche: i conteggi inviati restano com'erano.";
    private static final String SCADUTE_CONTEGGI =
            "Il termine fissato dal Banco per le rettifiche è scaduto: i conteggi inviati restano com'erano.";

    static Stream<Arguments> rettificheAmmesse() {
        return Stream.of(
                Arguments.of("senza scadenza", new FinestraCorrezioni(true, null),
                        SCADENZA.plusSeconds(UN_GIORNO_IN_SECONDI), TipoScheda.OPT),
                Arguments.of("alla scadenza compresa", new FinestraCorrezioni(true, SCADENZA), SCADENZA,
                        TipoScheda.OPERATORE));
    }

    @ParameterizedTest(name = "Rettifica ammessa {0}")
    @MethodSource("rettificheAmmesse")
    void rettificaAmmessa(String caso, FinestraCorrezioni finestra, Instant ora, TipoScheda tipo) {
        assertThatCode(() -> finestra.verifica(ora, tipo)).doesNotThrowAnyException();
    }

    static Stream<Arguments> rettificheRifiutate() {
        return Stream.of(
                Arguments.of("chiusa", new FinestraCorrezioni(false, null), SCADENZA, TipoScheda.OPERATORE,
                        CHIUSE_SCHEDA),
                Arguments.of("scaduta", new FinestraCorrezioni(true, SCADENZA), SCADENZA.plusSeconds(1),
                        TipoScheda.OPERATORE, SCADUTE_SCHEDA),
                Arguments.of("chiusa", new FinestraCorrezioni(false, null), SCADENZA, TipoScheda.OPT,
                        CHIUSE_CONTEGGI),
                Arguments.of("scaduta", new FinestraCorrezioni(true, SCADENZA), SCADENZA.plusMillis(1),
                        TipoScheda.OPT, SCADUTE_CONTEGGI));
    }

    /** Il messaggio parla della scheda per un operatore e dei conteggi inviati per una OPT. */
    @ParameterizedTest(name = "Finestra {0}, scheda {3}: conflitto «{4}»")
    @MethodSource("rettificheRifiutate")
    void rettificaRifiutata(String caso, FinestraCorrezioni finestra, Instant ora, TipoScheda tipo,
            String messaggio) {
        assertThatThrownBy(() -> finestra.verifica(ora, tipo))
                .isInstanceOf(ConflittoMonitoraggioException.class)
                .hasMessage(messaggio);
    }

    static Stream<Arguments> stati() {
        return Stream.of(
                Arguments.of("disattivata", new FinestraCorrezioni(false, null), SCADENZA, Stato.CHIUSA),
                Arguments.of("disattivata: la scadenza non conta", new FinestraCorrezioni(false, SCADENZA),
                        SCADENZA.minusSeconds(60), Stato.CHIUSA),
                Arguments.of("senza scadenza", new FinestraCorrezioni(true, null), SCADENZA, Stato.APERTA),
                Arguments.of("alla scadenza", new FinestraCorrezioni(true, SCADENZA), SCADENZA, Stato.APERTA),
                Arguments.of("dopo la scadenza", new FinestraCorrezioni(true, SCADENZA), SCADENZA.plusMillis(1),
                        Stato.SCADUTA));
    }

    @ParameterizedTest(name = "Finestra {0}: {3}")
    @MethodSource("stati")
    @DisplayName("Lo stato distingue finestra chiusa, aperta e scaduta; la scadenza è ancora dentro la finestra")
    void stato(String caso, FinestraCorrezioni finestra, Instant ora, Stato atteso) {
        assertThat(finestra.stato(ora)).isEqualTo(atteso);
    }
}
