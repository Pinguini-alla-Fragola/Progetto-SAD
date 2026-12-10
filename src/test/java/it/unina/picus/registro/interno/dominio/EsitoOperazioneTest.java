package it.unina.picus.registro.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Test di unità della #376 sull'esito ricavato dallo stato della risposta HTTP (story #373, criteri 1 e 2).
 *
 * I casi seguono le classi di equivalenza dichiarate nel Javadoc di EsitoOperazione.daStato (riuscita sotto 400,
 * negata per 401, 403 e 429, conflitto per 409 e 412, dati non validi per gli altri 4xx, errore da 500) e i valori
 * limite ai bordi di ogni classe.
 */
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Esito di un'operazione dallo stato HTTP")
class EsitoOperazioneTest {

    @ParameterizedTest(name = "stato {0} -> {1}")
    @CsvSource({
        "200, RIUSCITA",
        "201, RIUSCITA",
        "204, RIUSCITA",
        "302, RIUSCITA",
        "399, RIUSCITA",
        "400, NON_VALIDA",
        "401, NEGATA",
        "402, NON_VALIDA",
        "403, NEGATA",
        "404, NON_VALIDA",
        "405, NON_VALIDA",
        "408, NON_VALIDA",
        "409, CONFLITTO",
        "410, NON_VALIDA",
        "412, CONFLITTO",
        "413, NON_VALIDA",
        "415, NON_VALIDA",
        "422, NON_VALIDA",
        "428, NON_VALIDA",
        "429, NEGATA",
        "430, NON_VALIDA",
        "499, NON_VALIDA",
        "500, ERRORE",
        "502, ERRORE",
        "503, ERRORE",
        "599, ERRORE"
    })
    @DisplayName("Ogni stato HTTP ha l'esito della propria classe, anche ai bordi")
    void esitoDalloStato(int stato, EsitoOperazione atteso) {
        assertThat(EsitoOperazione.daStato(stato)).isEqualTo(atteso);
    }

    @Test
    @DisplayName("Solo gli stati sotto 400 sono riusciti: un rifiuto o un errore non passa mai per riuscito")
    void soloSotto400Riuscita() {
        assertThat(IntStream.range(100, 400)).allSatisfy(
                stato -> assertThat(EsitoOperazione.daStato(stato)).as("stato %d", stato)
                        .isEqualTo(EsitoOperazione.RIUSCITA));
        assertThat(IntStream.range(400, 600)).allSatisfy(
                stato -> assertThat(EsitoOperazione.daStato(stato)).as("stato %d", stato)
                        .isNotEqualTo(EsitoOperazione.RIUSCITA));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "RIUSCITA, Riuscita",
        "NEGATA, Negata",
        "NON_VALIDA, Dati non validi",
        "CONFLITTO, In conflitto",
        "ERRORE, Errore"
    })
    @DisplayName("Ogni esito ha il nome mostrato al Banco, senza codici tecnici")
    void etichetta(EsitoOperazione esito, String etichetta) {
        assertThat(esito.etichetta()).isEqualTo(etichetta);
    }
}