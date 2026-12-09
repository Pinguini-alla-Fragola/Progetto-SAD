package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
@DisplayName("Comuni in cui lavora l'operatore")
class ComuniDiLavoroTest {

    private static final String CATALOGO_SCONOSCIUTO = "Scegli i comuni dall'elenco";
    private static final String TROPPI = "Puoi indicare fino a 15 comuni oltre a quello scelto dal Banco";

    /** Catalogo finto: i codici ISTAT diventano il codice interno, «comune-NN» esiste così com'è. */
    private static final Map<String, String> ISTAT = Map.of("063059", "portici", "063060", "pozzuoli");
    private static final Function<String, Optional<String>> CATALOGO = codice -> Optional.ofNullable(
            ISTAT.getOrDefault(codice, codice.equals("portici") || codice.equals("pozzuoli")
                    || codice.equals("napoli") || codice.startsWith("comune-") ? codice : null));

    @Test
    @DisplayName("Si salvano con il codice del catalogo, nell'ordine indicato, senza ripetizioni e senza il Banco")
    void canoniciSenzaRipetizioni() {
        var comuni = ComuniDiLavoro.da(List.of("063060", "napoli", "portici", "pozzuoli", "063059"), "napoli",
                CATALOGO);

        assertThat(comuni.codici()).containsExactly("pozzuoli", "portici");
        assertThat(ComuniDiLavoro.da(List.of(), "napoli", CATALOGO).codici()).isEmpty();
    }

    @Test
    @DisplayName("Un comune sconosciuto, vuoto, troppo lungo o con caratteri di controllo non si salva")
    void nonDelCatalogo() {
        var cercati = new ArrayList<String>();
        Function<String, Optional<String>> catalogo = codice -> {
            cercati.add(codice);
            return CATALOGO.apply(codice);
        };
        for (String codice : Arrays.asList("altrove", "", "  ", null, "c".repeat(51), "comune-\u0000")) {
            List<String> indicati = Arrays.asList("portici", codice);
            assertThatThrownBy(() -> ComuniDiLavoro.da(indicati, "napoli", catalogo))
                    .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                            .containsExactly(Map.entry(ComuniDiLavoro.CAMPO, CATALOGO_SCONOSCIUTO)));
        }
        assertThat(cercati).as("solo i codici leggibili si cercano nel catalogo").containsOnly("portici", "altrove");
    }

    @Test
    @DisplayName("Fino a 15 comuni oltre a quello del Banco; con più di 16 codici non si cerca nemmeno")
    void massimo() {
        List<String> quindici = comuni(15);
        var conBanco = new ArrayList<>(quindici);
        conBanco.add("napoli");
        assertThat(ComuniDiLavoro.da(conBanco, "napoli", CATALOGO).codici()).hasSize(ComuniDiLavoro.MASSIMO);

        var sedici = comuni(16);
        assertThatThrownBy(() -> ComuniDiLavoro.da(sedici, "napoli", CATALOGO))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsExactly(Map.entry(ComuniDiLavoro.CAMPO, TROPPI)));

        var cercati = new ArrayList<String>();
        var diciassette = comuni(17);
        assertThatThrownBy(() -> ComuniDiLavoro.da(diciassette, "napoli", codice -> {
            cercati.add(codice);
            return CATALOGO.apply(codice);
        })).isInstanceOf(ProfiloNonValidoException.class);
        assertThat(cercati).isEmpty();
    }

    @Test
    @DisplayName("Le ripetizioni non contano nel massimo")
    void ripetizioni() {
        var indicati = new ArrayList<>(comuni(15));
        indicati.add("comune-01");
        assertThat(ComuniDiLavoro.da(indicati, "napoli", CATALOGO).codici()).hasSize(15);
    }

    private static List<String> comuni(int quanti) {
        return IntStream.rangeClosed(1, quanti).mapToObj(n -> String.format("comune-%02d", n)).toList();
    }
}
