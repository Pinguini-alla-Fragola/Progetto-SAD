package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.ErogatoreCandidato;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;

/** Fatti della ricerca che gli stati della pratica usano come guardie. */
@Tag("unit")
@DisplayName("Ricerca dell'erogatore di una pratica")
class RicercaPraticaTest {

    private static final UUID RICHIESTA = UUID.randomUUID();
    private static final UUID LOCALE = UUID.randomUUID();
    private static final UUID CENTRO = UUID.randomUUID();

    @Test
    @DisplayName("Storico e opzioni si leggono solo alla prima domanda, una volta")
    void letturaPigra() {
        var letture = new AtomicInteger();
        var ricerca = RicercaPratica.daLeggere(() -> {
            letture.incrementAndGet();
            return List.of();
        }, () -> {
            letture.incrementAndGet();
            return List.of(opzione(LOCALE, AmbitoContatto.STESSO_COMUNE));
        });
        assertThat(letture).hasValue(0);

        ricerca.opzioniEsaurite();
        ricerca.compatibili();
        ricerca.contattoInAttesa();

        assertThat(letture).hasValue(2);
    }

    @Test
    @DisplayName("Conta l'ultimo contatto di ogni opzione")
    void ultimoContattoPerOpzione() {
        var primo = contatto(LOCALE, AmbitoContatto.STESSO_COMUNE, EsitoContatto.NON_DISPONIBILE);
        var secondo = contatto(LOCALE, AmbitoContatto.STESSO_COMUNE, EsitoContatto.DISPONIBILE);
        var ricerca = RicercaPratica.di(List.of(primo, secondo), List::of);

        assertThat(ricerca.ultimoPer(LOCALE, AmbitoContatto.STESSO_COMUNE)).contains(secondo);
        assertThat(ricerca.ultimoPer(LOCALE, AmbitoContatto.COMUNE_LIMITROFO)).isEmpty();
    }

    @Test
    @DisplayName("Gli erogatori ritirati escono dalle opzioni compatibili")
    void ritiratiEsclusi() {
        var ritiro = contatto(LOCALE, AmbitoContatto.STESSO_COMUNE, EsitoContatto.RITIRATO);
        var ricerca = RicercaPratica.di(List.of(ritiro), () -> List.of(opzione(LOCALE, AmbitoContatto.STESSO_COMUNE),
                opzione(CENTRO, AmbitoContatto.CENTRO_PICUS_A_DISTANZA)));

        assertThat(ricerca.ritirato(LOCALE)).isTrue();
        assertThat(ricerca.compatibili()).extracting(ErogatoreCandidato::accountId).containsExactly(CENTRO);
        assertThat(ricerca.compatibile(LOCALE, AmbitoContatto.STESSO_COMUNE)).isFalse();
    }

    @Test
    @DisplayName("Il Centro PICUS a distanza si interpella dopo aver sentito i locali")
    void distanzaDopoILocali() {
        var opzioni = List.of(opzione(LOCALE, AmbitoContatto.STESSO_COMUNE),
                opzione(CENTRO, AmbitoContatto.CENTRO_PICUS_A_DISTANZA));

        assertThat(RicercaPratica.di(List.of(), () -> opzioni).bloccoInterpelloADistanza())
                .contains(BloccoRicerca.LOCALI_DA_VALUTARE);
        var diniego = contatto(LOCALE, AmbitoContatto.STESSO_COMUNE, EsitoContatto.NON_DISPONIBILE);
        var dopoIlDiniego = RicercaPratica.di(List.of(diniego), () -> opzioni);
        assertThat(dopoIlDiniego.bloccoInterpelloADistanza()).isEmpty();
        assertThat(dopoIlDiniego.bloccoRifiuto()).as("resta il Centro a distanza")
                .contains(BloccoRicerca.OPZIONI_DA_VALUTARE);
    }

    @Test
    @DisplayName("Il contatto in attesa blocca il rifiuto prima delle opzioni")
    void attesaPrimaDelleOpzioni() {
        var attesa = contatto(LOCALE, AmbitoContatto.STESSO_COMUNE, EsitoContatto.IN_ATTESA);
        var ricerca = RicercaPratica.di(List.of(attesa),
                () -> List.of(opzione(CENTRO, AmbitoContatto.CENTRO_PICUS_A_DISTANZA)));

        assertThat(ricerca.bloccoRifiuto()).contains(BloccoRicerca.CONTATTO_IN_ATTESA);
    }

    @Test
    @DisplayName("Ogni blocco ha un messaggio per il conflitto e un suggerimento per l'interfaccia")
    void blocchiConTesti() {
        for (var blocco : BloccoRicerca.values()) {
            assertThat(blocco.messaggio()).isNotBlank();
            assertThat(blocco.suggerimento()).isNotBlank();
        }
    }

    private static ContattoDisponibilita contatto(UUID erogatore, AmbitoContatto ambito, EsitoContatto esito) {
        return new ContattoDisponibilita(UUID.randomUUID(), RICHIESTA, erogatore, ambito, esito,
                Instant.parse("2026-11-01T10:00:00Z"));
    }

    private static ErogatoreCandidato opzione(UUID erogatore, AmbitoContatto ambito) {
        return new ErogatoreCandidato(erogatore, "Erogatore", null, "napoli", ambito, List.of());
    }
}
