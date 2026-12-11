package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;

/**
 * Riga dei contatti e storico del pannello laterale nella pagina della richiesta del Banco: lo storico parte dal
 * contatto più recente, il riassunto conta ogni erogatore una volta con l'esito del suo ultimo contatto.
 */
@Tag("unit")
@DisplayName("Storico dei contatti della pagina della richiesta")
class StoricoContattiVistaTest {

    private static final UUID RICHIESTA = UUID.randomUUID();
    private static final UUID AURORA = UUID.randomUUID();
    private static final UUID BORGO = UUID.randomUUID();
    private static final UUID SCONOSCIUTO = UUID.randomUUID();

    @Test
    @DisplayName("Senza contatti lo storico è vuoto e non c'è nulla da contare")
    void senzaContatti() {
        StoricoContattiVista vista = StoricoContattiVista.di(List.of(), Map.of());

        assertThat(vista.voci()).isEmpty();
        assertThat(vista.conteggi()).isEmpty();
        assertThat(vista).extracting(StoricoContattiVista::erogatori, StoricoContattiVista::titolo)
                .containsExactly(0, "0 erogatori contattati");
    }

    @Test
    @DisplayName("Lo storico va dal più recente, con la data a Roma e l'esito a parole")
    void storicoDalPiuRecente() {
        Instant primo = Instant.parse("2026-12-03T08:15:00Z");
        Instant secondo = Instant.parse("2026-12-04T16:40:00Z");
        StoricoContattiVista vista = StoricoContattiVista.di(List.of(
                contatto(AURORA, EsitoContatto.NON_DISPONIBILE, primo),
                contatto(SCONOSCIUTO, EsitoContatto.IN_ATTESA, secondo)), Map.of(AURORA, "OPT Aurora"));

        assertThat(vista.voci()).extracting(StoricoContattiVista.Voce::erogatore)
                .containsExactly("Erogatore", "OPT Aurora");
        assertThat(vista.voci().getFirst())
                .extracting(StoricoContattiVista.Voce::chiesta, StoricoContattiVista.Voce::testoEsito,
                        StoricoContattiVista.Voce::inviatoIl)
                .as("la voce più recente, con la data a Roma")
                .containsExactly("Chiesta il 4 dic alle 17:40", "In attesa di risposta", secondo);
        assertThat(vista.voci().getLast().testoEsito()).isEqualTo("Non disponibile");
        assertThat(vista.titolo()).isEqualTo("2 erogatori contattati");
    }

    @Test
    @DisplayName("Il riassunto conta ogni erogatore una volta, con l'esito dell'ultimo contatto e il plurale giusto")
    void riassuntoPerUltimoEsito() {
        Instant ora = Instant.parse("2026-12-05T09:00:00Z");
        StoricoContattiVista vista = StoricoContattiVista.di(List.of(
                contatto(AURORA, EsitoContatto.RITIRATO, ora.minusSeconds(7200)),
                contatto(BORGO, EsitoContatto.NON_DISPONIBILE, ora.minusSeconds(3600)),
                contatto(AURORA, EsitoContatto.DISPONIBILE, ora),
                contatto(SCONOSCIUTO, EsitoContatto.NON_DISPONIBILE, ora)), Map.of());

        assertThat(vista.voci()).hasSize(4);
        assertThat(vista.erogatori()).isEqualTo(3);
        assertThat(vista.conteggi())
                .extracting(StoricoContattiVista.Conteggio::testo, StoricoContattiVista.Conteggio::esito,
                        StoricoContattiVista.Conteggio::quanti)
                .containsExactly(tuple("1 disponibile", EsitoContatto.DISPONIBILE, 1),
                        tuple("2 non disponibili", EsitoContatto.NON_DISPONIBILE, 2));
    }

    @Test
    @DisplayName("I riquadri della scheda contano gli erogatori per esito dell'ultimo contatto, anche quando sono zero")
    void erogatoriPerEsito() {
        Instant ora = Instant.parse("2026-12-05T09:00:00Z");
        StoricoContattiVista vista = StoricoContattiVista.di(List.of(
                contatto(AURORA, EsitoContatto.NON_DISPONIBILE, ora.minusSeconds(7200)),
                contatto(AURORA, EsitoContatto.DISPONIBILE, ora.minusSeconds(3600)),
                contatto(BORGO, EsitoContatto.IN_ATTESA, ora)), Map.of());

        // Aurora ha due contatti ma conta una volta, con il suo ultimo esito.
        assertThat(vista.erogatoriCon("DISPONIBILE")).isEqualTo(1);
        assertThat(vista.erogatoriCon("IN_ATTESA")).isEqualTo(1);
        assertThat(vista.erogatoriCon("NON_DISPONIBILE")).isZero();
        assertThat(StoricoContattiVista.di(List.of(), Map.of()).erogatoriCon("DISPONIBILE")).isZero();
    }

    @Test
    @DisplayName("Un solo erogatore contattato si dice al singolare")
    void titoloAlSingolare() {
        StoricoContattiVista vista = StoricoContattiVista.di(
                List.of(contatto(BORGO, EsitoContatto.RITIRATO, Instant.parse("2026-12-05T09:00:00Z"))), Map.of());

        assertThat(vista.titolo()).isEqualTo("1 erogatore contattato");
        assertThat(vista.conteggi()).extracting(StoricoContattiVista.Conteggio::testo).containsExactly("1 ritirata");
        assertThat(vista.voci().getFirst().testoEsito()).isEqualTo("Richiesta ritirata");
    }

    private static ContattoDisponibilita contatto(UUID erogatore, EsitoContatto esito, Instant inviatoIl) {
        return new ContattoDisponibilita(UUID.randomUUID(), RICHIESTA, erogatore, AmbitoContatto.STESSO_COMUNE, esito,
                inviatoIl);
    }
}
