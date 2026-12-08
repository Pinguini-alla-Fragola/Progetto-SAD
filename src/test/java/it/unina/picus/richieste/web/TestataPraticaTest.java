package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;

/** Fatti della testata della pratica che la pagina scrive a parole. */
@DisplayName("Testata della pratica: destinatario a parole")
class TestataPraticaTest {

    @Test
    @DisplayName("Persona, nucleo senza numero, nucleo con il numero al singolare e al plurale")
    void destinatario() {
        assertThat(ContattiViewController.destinatario(TipoDestinatario.PERSONA, null)).isEqualTo("Persona");
        assertThat(ContattiViewController.destinatario(TipoDestinatario.NUCLEO, null)).isEqualTo("Nucleo familiare");
        assertThat(ContattiViewController.destinatario(TipoDestinatario.NUCLEO, 1))
                .isEqualTo("Nucleo familiare · 1 persona");
        assertThat(ContattiViewController.destinatario(TipoDestinatario.NUCLEO, 5))
                .isEqualTo("Nucleo familiare · 5 persone");
    }
}
