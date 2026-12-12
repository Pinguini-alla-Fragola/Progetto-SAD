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
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@Tag("unit")
@DisplayName("Comuni in cui lavora l'operatore")
class ComuniDiLavoroTest {

    private static final String CATALOGO_SCONOSCIUTO = "Scegli i comuni dall'elenco";
    /** Un carattere oltre la lunghezza massima di un codice del catalogo (50). */
    private static final int LUNGHEZZA_OLTRE_IL_MASSIMO = 51;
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

    @ParameterizedTest(name = "[{index}] il comune «{0}» non si salva")
    @MethodSource("codiciNonDelCatalogo")
    @DisplayName("Un comune sconosciuto, vuoto, troppo lungo o con caratteri di controllo non si salva")
    void nonDelCatalogo(String codice, List<String> cercatiAttesi) {
        var cercati = new ArrayList<String>();
        Function<String, Optional<String>> catalogo = cercato -> {
            cercati.add(cercato);
            return CATALOGO.apply(cercato);
        };
        List<String> indicati = Arrays.asList("portici", codice);

        assertThatThrownBy(() -> ComuniDiLavoro.da(indicati, "napoli", catalogo))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsExactly(Map.entry(ComuniDiLavoro.CAMPO, CATALOGO_SCONOSCIUTO)));
        assertThat(cercati).as("solo i codici leggibili si cercano nel catalogo").isEqualTo(cercatiAttesi);
    }

    static Stream<Arguments> codiciNonDelCatalogo() {
        List<String> soloPortici = List.of("portici");
        return Stream.of(
                Arguments.of("altrove", List.of("portici", "altrove")),
                Arguments.of("", soloPortici),
                Arguments.of("  ", soloPortici),
                Arguments.of(null, soloPortici),
                Arguments.of("c".repeat(LUNGHEZZA_OLTRE_IL_MASSIMO), soloPortici),
                Arguments.of("comune-\u0000", soloPortici));
    }

    @Test
    @DisplayName("Fino a 15 comuni oltre a quello del Banco; con più di 16 codici non si cerca nemmeno")
    void massimo() {
        List<String> quindici = comuni(15);
        var conBanco = new ArrayList<>(quindici);
        conBanco.add("napoli");
        assertThat(ComuniDiLavoro.da(conBanco, "napoli", CATALOGO).codici()).as("quindici più il Banco")
                .hasSize(ComuniDiLavoro.MASSIMO);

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
        assertThat(cercati).as("oltre sedici codici non si cerca nel catalogo").isEmpty();
    }

    @Test
    @DisplayName("Le ripetizioni non contano nel massimo")
    void ripetizioni() {
        var indicati = new ArrayList<>(comuni(15));
        indicati.add("comune-01");
        assertThat(ComuniDiLavoro.da(indicati, "napoli", CATALOGO).codici()).hasSize(ComuniDiLavoro.MASSIMO);
    }

    private static List<String> comuni(int quanti) {
        return IntStream.rangeClosed(1, quanti).mapToObj(n -> String.format("comune-%02d", n)).toList();
    }
}
