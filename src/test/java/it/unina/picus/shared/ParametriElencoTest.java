package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Parametri degli elenchi paginati: valori predefiniti, limiti e segnalazione di tutti i campi da correggere. */
@Tag("unit")
@DisplayName("Parametri degli elenchi paginati")
class ParametriElencoTest {

    private static final Map<String, String> STATI = Map.of("attivo", "ATTIVO", "revocato", "REVOCATO");

    @Test
    @DisplayName("Senza parametri vale la prima pagina da 20 elementi, senza testo né filtri")
    void predefiniti() {
        var parametri = new ParametriElenco();

        assertThat(parametri.paginazione(null, " ")).isEqualTo(Paginazione.PRIMA);
        assertThat(parametri.testo(null)).isEmpty();
        assertThat(parametri.scelta("stato", "", STATI)).isNull();
        assertThat(parametri.numero("anno", null, 9999)).isNull();
        parametri.verifica();
    }

    @Test
    @DisplayName("Pagina e dimensione si leggono entro i limiti; testo e scelta senza spazi e senza distinguere "
            + "le maiuscole")
    void valoriAmmessi() {
        var parametri = new ParametriElenco();

        assertThat(parametri.paginazione(" 3 ", "100")).isEqualTo(new Paginazione(3, 100));
        assertThat(parametri.paginazione(String.valueOf(Paginazione.PAGINA_MASSIMA), "1"))
                .isEqualTo(new Paginazione(Paginazione.PAGINA_MASSIMA, 1));
        assertThat(parametri.testo("  Caritas  ")).isEqualTo("Caritas");
        assertThat(parametri.scelta("stato", " Revocato ", STATI)).isEqualTo("REVOCATO");
        assertThat(parametri.numero("anno", "2026", 9999)).isEqualTo(2026);
        parametri.verifica();
    }

    @ParameterizedTest(name = "pagina «{0}»")
    @ValueSource(strings = {"-1", "abc", "1.5", "10001", "99999999999999999999"})
    @DisplayName("Una pagina non ammessa si segnala, senza eccezioni di conversione")
    void paginaNonAmmessa(String pagina) {
        var parametri = new ParametriElenco();

        assertThat(parametri.paginazione(pagina, null)).isEqualTo(Paginazione.PRIMA);
        assertThatThrownBy(parametri::verifica).isInstanceOfSatisfying(ParametriElencoNonValidiException.class,
                errore -> assertThat(errore.campi()).containsOnlyKeys("pagina"));
    }

    @ParameterizedTest(name = "dimensione «{0}»")
    @ValueSource(strings = {"0", "101", "-5", "venti"})
    @DisplayName("La dimensione va da 1 a 100")
    void dimensioneNonAmmessa(String dimensione) {
        var parametri = new ParametriElenco();

        parametri.paginazione("0", dimensione);
        assertThatThrownBy(parametri::verifica).isInstanceOfSatisfying(ParametriElencoNonValidiException.class,
                errore -> assertThat(errore.campi())
                        .containsEntry("dimensione", "Indica da 1 a 100 elementi per pagina"));
    }

    @Test
    @DisplayName("Testo troppo lungo, filtro, numero, pagina e dimensione non ammessi si segnalano tutti insieme")
    void erroriRaccolti() {
        var parametri = new ParametriElenco();

        assertThat(parametri.testo("x".repeat(ParametriElenco.LUNGHEZZA_MASSIMA_TESTO)))
                .hasSize(ParametriElenco.LUNGHEZZA_MASSIMA_TESTO);
        assertThat(parametri.testo("x".repeat(ParametriElenco.LUNGHEZZA_MASSIMA_TESTO + 1))).isEmpty();
        assertThat(parametri.scelta("stato", "sospeso", STATI)).isNull();
        assertThat(parametri.numero("anno", "10000", 9999)).isNull();
        assertThat(parametri.paginazione("x", "0")).isEqualTo(Paginazione.PRIMA);

        assertThatThrownBy(parametri::verifica).isInstanceOfSatisfying(ParametriElencoNonValidiException.class,
                errore -> {
                    assertThat(errore.campi()).containsOnlyKeys("testo", "stato", "anno", "pagina", "dimensione")
                            .containsEntry("stato", "Filtro non valido")
                            .containsEntry("anno", "Valore non valido");
                    assertThat(errore.risposta().getStatusCode().value()).isEqualTo(400);
                    assertThat(errore.risposta().getBody().messaggio())
                            .isEqualTo(ParametriElencoNonValidiException.MESSAGGIO);
                });
    }

    @Test
    @DisplayName("Un testo con caratteri di controllo si scarta e si segnala")
    void testoConCaratteriDiControllo() {
        var parametri = new ParametriElenco();

        assertThat(parametri.testo("riga\nseconda")).isEmpty();
        assertThatThrownBy(parametri::verifica).isInstanceOfSatisfying(ParametriElencoNonValidiException.class,
                errore -> assertThat(errore.campi())
                        .containsEntry("testo", "Il testo da cercare contiene caratteri non ammessi"));
    }

    @Test
    @DisplayName("Il testo da cercare ammette al massimo 10 parole diverse; le ripetizioni non contano")
    void paroleMassime() {
        var ammesso = new ParametriElenco();
        String dieci = "uno due tre quattro cinque sei sette otto nove dieci";
        assertThat(ammesso.testo(dieci + " UNO Due")).isEqualTo(dieci + " UNO Due");
        ammesso.verifica();

        var troppe = new ParametriElenco();
        assertThat(troppe.testo(dieci + " undici")).isEmpty();
        assertThatThrownBy(troppe::verifica).isInstanceOfSatisfying(ParametriElencoNonValidiException.class,
                errore -> assertThat(errore.campi()).containsEntry("testo", "Cerca al massimo 10 parole"));
    }
}
