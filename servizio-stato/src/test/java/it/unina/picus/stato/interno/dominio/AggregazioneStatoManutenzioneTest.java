package it.unina.picus.stato.interno.dominio;

import static it.unina.picus.stato.api.StatoPubblico.StatoServizio.DEGRADATO;
import static it.unina.picus.stato.api.StatoPubblico.StatoServizio.IN_MANUTENZIONE;
import static it.unina.picus.stato.api.StatoPubblico.StatoServizio.NON_DISPONIBILE;
import static it.unina.picus.stato.api.StatoPubblico.StatoServizio.OPERATIVO;
import static it.unina.picus.stato.api.StatoPubblico.StatoServizio.SCONOSCIUTO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Named.named;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.stato.api.StatoPubblico.RiepilogoStato;
import it.unina.picus.stato.api.StatoPubblico.StatoServizio;
import it.unina.picus.stato.interno.dominio.AggregazioneStato.Valutazione;

/**
 * #309 · Test di unità del riepilogo generale quando uno o più servizi sono in manutenzione (#307). Il fermo previsto
 * non è un guasto: il riepilogo diventa MANUTENZIONE solo se non c'è nulla di peggio, mentre il guasto o il
 * rallentamento di un servizio non interessato continua a contare come prima.
 */
@Tag("task-309")
@Tag("unit")
@DisplayName("#309 · Riepilogo generale con servizi in manutenzione")
class AggregazioneStatoManutenzioneTest {

    private static Valutazione essenziale(StatoServizio stato) {
        return new Valutazione(stato, true);
    }

    private static Valutazione accessorio(StatoServizio stato) {
        return new Valutazione(stato, false);
    }

    static Stream<Arguments> casi() {
        return Stream.of(
            Arguments.of(named("solo il servizio essenziale in manutenzione",
                List.of(essenziale(IN_MANUTENZIONE), accessorio(OPERATIVO))), RiepilogoStato.MANUTENZIONE),
            Arguments.of(named("solo un servizio accessorio in manutenzione",
                List.of(essenziale(OPERATIVO), accessorio(IN_MANUTENZIONE))), RiepilogoStato.MANUTENZIONE),
            Arguments.of(named("tutti in manutenzione",
                List.of(essenziale(IN_MANUTENZIONE), accessorio(IN_MANUTENZIONE))), RiepilogoStato.MANUTENZIONE),
            Arguments.of(named("manutenzione e servizio senza rilevazione",
                List.of(essenziale(IN_MANUTENZIONE), accessorio(SCONOSCIUTO))), RiepilogoStato.MANUTENZIONE),
            Arguments.of(named("manutenzione e accessorio rallentato",
                List.of(essenziale(IN_MANUTENZIONE), accessorio(DEGRADATO))), RiepilogoStato.DEGRADATO),
            Arguments.of(named("manutenzione e accessorio non disponibile",
                List.of(essenziale(IN_MANUTENZIONE), accessorio(NON_DISPONIBILE))), RiepilogoStato.GUASTO_PARZIALE),
            Arguments.of(named("accessorio in manutenzione ed essenziale non disponibile",
                List.of(essenziale(NON_DISPONIBILE), accessorio(IN_MANUTENZIONE))), RiepilogoStato.INTERRUZIONE),
            Arguments.of(named("nessuna manutenzione, tutto operativo",
                List.of(essenziale(OPERATIVO), accessorio(OPERATIVO))), RiepilogoStato.OPERATIVO));
    }

    @ParameterizedTest(name = "{0} → {1}")
    @MethodSource("casi")
    @DisplayName("Il riepilogo dice «manutenzione» solo se non c'è nulla di peggio")
    void riepilogo(List<Valutazione> servizi, RiepilogoStato atteso) {
        assertThat(AggregazioneStato.riepilogo(servizi)).isEqualTo(atteso);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casi")
    @DisplayName("L'ordine dei servizi non cambia il riepilogo")
    void ordineIndifferente(List<Valutazione> servizi, RiepilogoStato atteso) {
        assertThat(AggregazioneStato.riepilogo(servizi.reversed())).isEqualTo(atteso);
    }
}
