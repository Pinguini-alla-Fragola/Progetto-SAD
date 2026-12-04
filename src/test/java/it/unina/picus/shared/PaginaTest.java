package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pagine degli elenchi: il totale si conta solo quando la pagina letta non lo dice già. */
@DisplayName("Pagine degli elenchi")
class PaginaTest {

    @Test
    @DisplayName("Una prima pagina non piena contiene tutto l'elenco: il conteggio non si esegue")
    void primaPaginaNonPiena() {
        var conteggi = new AtomicInteger();

        Pagina<String> pagina = Pagina.letta(List.of("a", "b"), new Paginazione(0, 3), () -> {
            conteggi.incrementAndGet();
            return 99;
        });

        assertThat(pagina).isEqualTo(new Pagina<>(List.of("a", "b"), 0, 3, 2));
        assertThat(conteggi).hasValue(0);
    }

    @Test
    @DisplayName("Una pagina piena o successiva alla prima chiede il totale a chi la legge")
    void totaleContatoQuandoServe() {
        assertThat(Pagina.letta(List.of("a", "b", "c"), new Paginazione(0, 3), () -> 7).totale()).isEqualTo(7);
        assertThat(Pagina.letta(List.of(), new Paginazione(2, 3), () -> 4).totale()).isEqualTo(4);
        assertThat(Pagina.vuota(new Paginazione(1, 5))).isEqualTo(new Pagina<>(List.of(), 1, 5, 0));
    }

    @Test
    @DisplayName("Le trasformazioni cambiano gli elementi e lasciano numero, dimensione e totale")
    void trasformazioni() {
        Pagina<Integer> pagina = Pagina.di(List.of(1, 2), new Paginazione(1, 2), 5);

        assertThat(pagina.map(numero -> "n" + numero)).isEqualTo(new Pagina<>(List.of("n1", "n2"), 1, 2, 5));
        assertThat(pagina.mapElenco(elenco -> elenco.stream().map(numero -> numero * 10).toList()))
                .isEqualTo(new Pagina<>(List.of(10, 20), 1, 2, 5));
    }

    @Test
    @DisplayName("La pagina chiesta resta entro i limiti anche se costruita direttamente")
    void limitiDellaPaginazione() {
        assertThat(new Paginazione(2, 20).primo()).isEqualTo(40);
        assertThatThrownBy(() -> new Paginazione(-1, 20)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Paginazione(Paginazione.PAGINA_MASSIMA + 1, 20))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Paginazione(0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Paginazione(0, Paginazione.DIMENSIONE_MASSIMA + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Il modello di ricerca trova il testo ovunque e lascia letterali i caratteri speciali di like")
    void modelloDiRicerca() {
        assertThat(RicercaTestuale.modello("Caritas")).isEqualTo("%caritas%");
        assertThat(RicercaTestuale.modello("50%_a!b")).isEqualTo("%50!%!_a!!b%");
    }
}
