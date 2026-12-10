package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;

/** Fatti della testata della pratica che la pagina scrive a parole. */
@Tag("unit")
@DisplayName("Testata della pratica: destinatario a parole")
class TestataPraticaTest {

    @ParameterizedTest(name = "{0} con {1} persone -> «{2}»")
    @CsvSource(delimiter = '|', value = {
            "PERSONA|   |Persona",
            "NUCLEO |   |Nucleo familiare",
            "NUCLEO | 1 |Nucleo familiare · 1 persona",
            "NUCLEO | 5 |Nucleo familiare · 5 persone"})
    @DisplayName("Persona, nucleo senza numero, nucleo con il numero al singolare e al plurale")
    void destinatario(TipoDestinatario tipo, Integer persone, String atteso) {
        assertThat(ContattiViewController.destinatario(tipo, persone)).isEqualTo(atteso);
    }
}
