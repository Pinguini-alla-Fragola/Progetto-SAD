package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.VoceMisura;

/** Le voci di un invio di conteggi si controllano tutte insieme, prima di salvarne anche una sola. */
@Tag("unit")
@DisplayName("Regola delle voci dei conteggi trimestrali")
class RegolaVociConteggiTest {

    private final RegolaVociConteggi regola = new RegolaVociConteggi(Set.of("MINORI", "ADULTI"), misura -> misura == 7);

    @Test
    @DisplayName("Voci ammesse, misura esistente e valori non negativi passano")
    void vociValide() {
        assertThatCode(() -> regola.verifica(List.of(
                new VoceMisura(7, " MINORI ", 0), new VoceMisura(7, "ADULTI", 12)))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Gli errori di tutte le voci arrivano insieme, ognuno sul proprio campo")
    void erroriRaccolti() {
        assertThat(errori(List.of(new VoceMisura(9, "MINORI", 1), new VoceMisura(7, "ANZIANI", 1),
                new VoceMisura(7, "ADULTI", -1))))
                .containsOnly(
                        Map.entry("misuraId", RegolaVociConteggi.MISURA_NON_VALIDA),
                        Map.entry("voci[1].voce", RegolaVociConteggi.VOCE_NON_AMMESSA),
                        Map.entry("voci[2].valore", RegolaVociConteggi.VALORE_NEGATIVO));
    }

    @Test
    @DisplayName("Una voce ripetuta per la stessa misura si segnala come duplicata anche se non è ammessa")
    void voceDuplicata() {
        assertThat(errori(List.of(new VoceMisura(7, "MINORI", 1), new VoceMisura(7, " MINORI", 2),
                new VoceMisura(7, "ANZIANI", 1), new VoceMisura(7, "ANZIANI", 1))))
                .containsOnly(
                        Map.entry("voci[1].voce", RegolaVociConteggi.VOCE_DUPLICATA),
                        Map.entry("voci[2].voce", RegolaVociConteggi.VOCE_NON_AMMESSA),
                        Map.entry("voci[3].voce", RegolaVociConteggi.VOCE_DUPLICATA));
    }

    @Test
    @DisplayName("Una voce mancante o senza codice non blocca il controllo delle altre")
    void voceMancante() {
        assertThat(errori(Arrays.asList(null, new VoceMisura(0, null, 1))))
                .containsOnly(
                        Map.entry("voci[0]", RegolaVociConteggi.VOCE_NON_VALIDA),
                        Map.entry("misuraId", RegolaVociConteggi.MISURA_NON_VALIDA),
                        Map.entry("voci[1].voce", RegolaVociConteggi.VOCE_NON_AMMESSA));
    }

    @Test
    @DisplayName("Il codice salvato è senza spazi esterni e vuoto se manca")
    void codice() {
        assertThat(RegolaVociConteggi.codice(new VoceMisura(7, "  MINORI ", 1))).isEqualTo("MINORI");
        assertThat(RegolaVociConteggi.codice(new VoceMisura(7, null, 1))).isEmpty();
    }

    private Map<String, String> errori(List<VoceMisura> voci) {
        var errore = catchThrowableOfType(DatiConteggiNonValidiException.class,
                () -> regola.verifica(voci));
        assertThat(errore).isNotNull();
        assertThat(errore.getMessage()).isEqualTo("Controlla i campi dei conteggi trimestrali.");
        return errore.campi();
    }
}
