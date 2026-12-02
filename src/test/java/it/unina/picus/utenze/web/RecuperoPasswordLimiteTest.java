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
import org.springframework.ui.ExtendedModelMap;

/** Apertura e uso dei link di recupero limitati per indirizzo IP, prima di qualsiasi lettura dei token. */
@DisplayName("Limite per IP sull'uso dei link di recupero della password")
class RecuperoPasswordLimiteTest {

    private static final Clock OROLOGIO = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);

    private final RecuperoPasswordController controller = new RecuperoPasswordController(
            Optional.empty(), Optional.empty(),
            new ConfigurazioneLimitatori().limitatoreRecuperoPassword(OROLOGIO),
            new ConfigurazioneLimitatori().limitatoreUsoLinkRecupero(OROLOGIO, 2));

    @Test
    @DisplayName("Oltre la soglia la pagina del link risponde 429 senza dire se il link è valido")
    void paginaDelLinkLimitata() {
        for (int i = 0; i < 2; i++) {
            var risposta = new MockHttpServletResponse();
            controller.mostraPagina("token-qualsiasi", new ExtendedModelMap(), richiesta("192.0.2.1"), risposta);
            assertThat(risposta.getStatus()).isEqualTo(HttpStatus.OK.value());
        }
        var modello = new ExtendedModelMap();
        var risposta = new MockHttpServletResponse();

        assertThat(controller.mostraPagina("token-qualsiasi", modello, richiesta("192.0.2.1"), risposta)).isEqualTo("recupero");
        assertThat(risposta.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        assertThat(modello.get("troppiTentativi")).isEqualTo(true);
        assertThat(modello.get("linkNonValido")).isEqualTo(false);

        var altroIndirizzo = new MockHttpServletResponse();
        controller.mostraPagina("token-qualsiasi", new ExtendedModelMap(), richiesta("192.0.2.2"), altroIndirizzo);
        assertThat(altroIndirizzo.getStatus()).isEqualTo(HttpStatus.OK.value());
        var senzaLink = new MockHttpServletResponse();
        controller.mostraPagina(null, new ExtendedModelMap(), richiesta("192.0.2.1"), senzaLink);
        assertThat(senzaLink.getStatus()).as("il modulo di richiesta resta raggiungibile").isEqualTo(HttpStatus.OK.value());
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
