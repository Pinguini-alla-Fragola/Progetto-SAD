package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ExtendedModelMap;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService;

/** Verifica dei link di attivazione limitata per indirizzo IP, prima di qualsiasi lettura del token. */
@DisplayName("Limite per IP sulla verifica dei link di attivazione")
class AttivazioneLimiteTest {

    private static final Clock OROLOGIO = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);

    private final AttivazioneController controller = new AttivazioneController(
            mock(AttivazioneUtenzaService.class), new ConfigurazioneLimitatori().limitatoreUsoLinkAttivazione(OROLOGIO, 2));

    @Test
    @DisplayName("Oltre la soglia la verifica del link risponde 429 senza dire se il link è valido")
    void verificaDelLinkLimitata() {
        var corpo = new AttivazioneController.VerificaLink("token-qualsiasi");
        for (int i = 0; i < 2; i++) {
            var esito = controller.verificaLink(corpo, richiesta("192.0.2.1"));
            assertThat(esito.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(esito.getBody()).asInstanceOf(InstanceOfAssertFactories.MAP).containsEntry("valido", false);
        }

        var esito = controller.verificaLink(corpo, richiesta("192.0.2.1"));

        assertThat(esito.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(esito.getBody()).isEqualTo(new ErroreApi("TOO_MANY_REQUESTS", AttivazioneController.MESSAGGIO_TROPPI_TENTATIVI, Map.of()));
        assertThat(controller.verificaLink(corpo, richiesta("192.0.2.2")).getStatusCode())
                .as("un altro indirizzo ha il suo limite").isEqualTo(HttpStatus.OK);
        assertThat(new AttivazioneViewController().mostraPaginaAttivazione(new ExtendedModelMap()))
                .as("la pagina con la richiesta di un nuovo link resta raggiungibile").isEqualTo("credenziali");
    }

    private static MockHttpServletRequest richiesta(String indirizzo) {
        var richiesta = new MockHttpServletRequest();
        richiesta.setRemoteAddr(indirizzo);
        return richiesta;
    }
}
