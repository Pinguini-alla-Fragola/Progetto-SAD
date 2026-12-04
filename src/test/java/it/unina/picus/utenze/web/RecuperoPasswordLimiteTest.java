package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** Apertura e uso dei link di recupero limitati per indirizzo IP, prima di qualsiasi lettura dei token. */
@DisplayName("Limite per IP sull'uso dei link di recupero della password")
class RecuperoPasswordLimiteTest {

    private static final Clock OROLOGIO = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);

    private final RecuperoPasswordController controller = new RecuperoPasswordController(
            Optional.empty(), Optional.empty(),
            new ConfigurazioneLimitatori().limitatoreRecuperoPassword(OROLOGIO),
            new ConfigurazioneLimitatori().limitatoreUsoLinkRecupero(OROLOGIO, 2));

    @Test
    @DisplayName("Oltre la soglia la verifica del link risponde 429 senza dire se il link è valido")
    void verificaDelLinkLimitata() {
        var corpo = new RecuperoPasswordController.VerificaLink("token-qualsiasi");
        for (int i = 0; i < 2; i++) {
            var esito = controller.verificaLink(corpo, richiesta("192.0.2.1"));
            assertThat(esito.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(esito.getBody()).containsEntry("valido", false);
        }

        var esito = controller.verificaLink(corpo, richiesta("192.0.2.1"));

        assertThat(esito.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(esito.getBody()).containsOnlyKeys("messaggio")
                .containsEntry("messaggio", RecuperoPasswordController.MESSAGGIO_TROPPI_TENTATIVI);
        assertThat(controller.verificaLink(corpo, richiesta("192.0.2.2")).getStatusCode())
                .as("un altro indirizzo ha il suo limite").isEqualTo(HttpStatus.OK);
        assertThat(controller.mostraPagina()).as("la pagina con il modulo di richiesta resta raggiungibile")
                .isEqualTo("recupero");
    }

    @Test
    @DisplayName("Oltre la soglia la conferma della nuova password risponde 429 prima di leggere il token")
    void confermaLimitata() {
        var corpo = new RecuperoPasswordController.RichiestaCambioPassword("token-qualsiasi", "Password-sintetica-1");
        for (int i = 0; i < 2; i++) {
            assertThat(controller.cambiaPassword(corpo, richiesta("192.0.2.3"), new MockHttpServletResponse())
                    .getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        }

        var esito = controller.cambiaPassword(corpo, richiesta("192.0.2.3"), new MockHttpServletResponse());

        assertThat(esito.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(esito.getBody()).containsEntry("messaggio", RecuperoPasswordController.MESSAGGIO_TROPPI_TENTATIVI);
    }

    private static MockHttpServletRequest richiesta(String indirizzo) {
        var richiesta = new MockHttpServletRequest();
        richiesta.setRemoteAddr(indirizzo);
        return richiesta;
    }
}
