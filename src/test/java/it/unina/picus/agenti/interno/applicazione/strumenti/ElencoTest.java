package it.unina.picus.agenti.interno.applicazione.strumenti;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.shared.Paginazione;

@DisplayName("Assistenti AI: pagine degli elenchi numerate da 1")
@Tag("unit")
@Tag("task-607")
class ElencoTest {

    private static final List<Integer> CINQUANTA = IntStream.rangeClosed(1, 50).boxed().toList();

    @Test
    @DisplayName("Un elenco completo si divide in pagine: numero, pagine, totale ed elementi")
    void pagine() {
        Elenco<Integer> seconda = Elenco.di(CINQUANTA, new Paginazione(1, 20));

        assertThat(seconda.pagina()).isEqualTo(2);
        assertThat(seconda.pagine()).isEqualTo(3);
        assertThat(seconda.totale()).isEqualTo(50);
        assertThat(seconda.elementi()).containsExactlyElementsOf(CINQUANTA.subList(20, 40));
        assertThat(Elenco.di(CINQUANTA, new Paginazione(2, 20)).elementi()).hasSize(10);
    }

    @Test
    @DisplayName("Oltre l'ultima pagina e su un elenco vuoto non c'è nessun elemento")
    void oltreLaFine() {
        assertThat(Elenco.di(CINQUANTA, new Paginazione(9, 20)).elementi()).isEmpty();
        Elenco<Integer> vuoto = Elenco.di(List.<Integer>of(), new Paginazione(0, 20));
        assertThat(vuoto.pagine()).isZero();
        assertThat(vuoto.totale()).isZero();
    }
}
