package it.unina.picus.aggiornamenti.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpSession;

import it.unina.picus.aggiornamenti.interno.applicazione.RegistroConnessioni;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

@Tag("unit")
@Tag("task-442")
@DisplayName("#439 AC4 Riconnessione al flusso SSE")
class EventiControllerTest {

    private final RegistroConnessioni registro = mock(RegistroConnessioni.class);
    private final EventiController eventi = new EventiController(registro, Duration.ofMinutes(5));
    private final IdentitaAutenticata utente = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);
    private final MockHttpSession sessione = new MockHttpSession();

    @ParameterizedTest(name = "Registro pieno con Last-Event-ID {0}, il browser può ritentare")
    @NullSource
    @ValueSource(strings = "precedente")
    void limiteTemporaneo(String ultimoEvento) throws IOException {
        when(registro.apri(eq(utente), same(sessione), any())).thenReturn(Optional.empty());

        var risposta = eventi.apri(utente, sessione, ultimoEvento);

        assertThat(risposta.getStatusCode()).as("limite dei flussi").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(risposta.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).as("attesa in secondi").isEqualTo("30");
        assertThat(risposta.getBody()).as("nessun flusso aperto").isNull();
        verify(registro).apri(eq(utente), same(sessione), any());
    }

    @Test
    @DisplayName("Una scheda già sostituita non occupa un nuovo posto nel registro")
    void riconnessioneDefinitivamenteChiusa() throws IOException {
        var risposta = eventi.apri(utente, sessione, "sostituito");

        assertThat(risposta.getStatusCode()).as("ferma la riconnessione automatica").isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(risposta.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).as("nessun ritento proposto").isNull();
        verifyNoInteractions(registro);
    }
}
