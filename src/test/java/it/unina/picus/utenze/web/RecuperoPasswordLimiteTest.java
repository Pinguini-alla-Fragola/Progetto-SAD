package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.interno.applicazione.LinkRecuperoNonValidoException;
import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService;
import it.unina.picus.utenze.interno.applicazione.RichiestaRecuperoPassword;

/** Apertura e uso dei link di recupero limitati per indirizzo IP, prima di qualsiasi lettura dei token. */
@DisplayName("Limite per IP sull'uso dei link di recupero della password")
class RecuperoPasswordLimiteTest {

    private static final Clock OROLOGIO = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);

    private final RecuperoPasswordService recupero = mock(RecuperoPasswordService.class);
    private final RecuperoPasswordController controller = new RecuperoPasswordController(
            recupero, mock(RichiestaRecuperoPassword.class),
            new ConfigurazioneLimitatori().limitatoreRecuperoPassword(OROLOGIO),
            new ConfigurazioneLimitatori().limitatoreEmailSenzaSessioneGiornaliere(OROLOGIO, 10),
            new ConfigurazioneLimitatori().limitatoreUsoLinkRecupero(OROLOGIO, 2));

    @Test
    @DisplayName("Oltre la soglia la verifica del link risponde 429 senza dire se il link è valido")
    void verificaDelLinkLimitata() {
        var corpo = new RecuperoPasswordController.VerificaLink("token-qualsiasi");
        for (int i = 0; i < 2; i++) {
            var esito = controller.verificaLink(corpo, richiesta("192.0.2.1"));
            assertThat(esito.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(esito.getBody()).asInstanceOf(InstanceOfAssertFactories.MAP).containsEntry("valido", false);
        }

        var esito = controller.verificaLink(corpo, richiesta("192.0.2.1"));

        assertThat(esito.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(esito.getBody()).isEqualTo(new ErroreApi("TOO_MANY_REQUESTS", RecuperoPasswordController.MESSAGGIO_TROPPI_TENTATIVI, Map.of()));
        assertThat(controller.verificaLink(corpo, richiesta("192.0.2.2")).getStatusCode())
                .as("un altro indirizzo ha il suo limite").isEqualTo(HttpStatus.OK);
        assertThat(new RecuperoPasswordViewController().mostraPagina()).as("la pagina con il modulo di richiesta resta raggiungibile")
                .isEqualTo("recupero");
    }

    @Test
    @DisplayName("Oltre la soglia la conferma della nuova password risponde 429 prima di leggere il token")
    void confermaLimitata() {
        doThrow(new LinkRecuperoNonValidoException()).when(recupero).cambiaPassword(anyString(), anyString());
        var corpo = new RecuperoPasswordController.RichiestaCambioPassword("token-qualsiasi", "Password-sintetica-1");
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> controller.cambiaPassword(corpo, richiesta("192.0.2.3"),
                    new MockHttpServletResponse())).isInstanceOf(LinkRecuperoNonValidoException.class);
        }

        var esito = controller.cambiaPassword(corpo, richiesta("192.0.2.3"), new MockHttpServletResponse());

        verify(recupero, times(2)).cambiaPassword(anyString(), anyString());

        assertThat(esito.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(esito.getBody()).isEqualTo(new ErroreApi("TOO_MANY_REQUESTS", RecuperoPasswordController.MESSAGGIO_TROPPI_TENTATIVI, Map.of()));
    }

    private static MockHttpServletRequest richiesta(String indirizzo) {
        var richiesta = new MockHttpServletRequest();
        richiesta.setRemoteAddr(indirizzo);
        return richiesta;
    }
}
