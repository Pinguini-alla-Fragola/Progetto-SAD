package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.interno.applicazione.LinkRecuperoNonValidoException;
import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService;
import it.unina.picus.utenze.interno.applicazione.RichiestaRecuperoPassword;

/** Apertura e uso dei link di recupero limitati per indirizzo IP, prima di qualsiasi lettura dei token. */
@Tag("unit")
@DisplayName("Limite per IP sull'uso dei link di recupero della password")
class RecuperoPasswordLimiteTest {

    private static final Clock OROLOGIO = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);
    private static final int SOGLIA = 2;
    private static final ErroreApi TROPPI_TENTATIVI =
            new ErroreApi("TOO_MANY_REQUESTS", RecuperoPasswordController.MESSAGGIO_TROPPI_TENTATIVI, Map.of());

    private final RecuperoPasswordService recupero = mock(RecuperoPasswordService.class);
    private final RecuperoPasswordController controller = new RecuperoPasswordController(
            recupero, mock(RichiestaRecuperoPassword.class),
            new ConfigurazioneLimitatori().limitatoreRecuperoPassword(OROLOGIO),
            new ConfigurazioneLimitatori().limitatoreEmailSenzaSessioneGiornaliere(OROLOGIO, 10),
            new ConfigurazioneLimitatori().limitatoreEmailSenzaSessioneTotale(OROLOGIO, 100),
            new ConfigurazioneLimitatori().limitatoreUsoLinkRecupero(OROLOGIO, SOGLIA));

    @Test
    @DisplayName("Fino alla soglia la verifica del link risponde normalmente")
    void verificheEntroLaSoglia() {
        assertThat(verificheFinoAllaSoglia()).allSatisfy(esito -> assertThat(esito)
                .extracting(ResponseEntity::getStatusCode, ResponseEntity::getBody)
                .containsExactly(HttpStatus.OK, new RecuperoPasswordController.EsitoVerificaRecupero(false)));
    }

    @Test
    @DisplayName("Oltre la soglia la verifica del link risponde 429 senza dire se il link è valido")
    void verificaDelLinkLimitata() {
        verificheFinoAllaSoglia();

        var esito = controller.verificaLink(verifica(), richiesta("192.0.2.1"));

        assertThat(esito).extracting(ResponseEntity::getStatusCode, ResponseEntity::getBody)
                .containsExactly(HttpStatus.TOO_MANY_REQUESTS, TROPPI_TENTATIVI);
    }

    @Test
    @DisplayName("Un altro indirizzo ha il suo limite e il modulo di richiesta resta raggiungibile")
    void altroIndirizzoEPaginaRaggiungibili() {
        verificheFinoAllaSoglia();

        assertThat(controller.verificaLink(verifica(), richiesta("192.0.2.2")).getStatusCode())
                .as("un altro indirizzo ha il suo limite").isEqualTo(HttpStatus.OK);
        assertThat(new RecuperoPasswordViewController().mostraPagina())
                .as("la pagina con il modulo di richiesta resta raggiungibile").isEqualTo("recupero");
    }

    @Test
    @DisplayName("Oltre la soglia la conferma della nuova password risponde 429 prima di leggere il token")
    void confermaLimitata() {
        doThrow(new LinkRecuperoNonValidoException()).when(recupero).cambiaPassword(anyString(), anyString());
        var corpo = new RecuperoPasswordController.RichiestaCambioPassword("token-qualsiasi", "Password-sintetica-1");
        List<Throwable> entroLaSoglia = IntStream.range(0, SOGLIA)
                .mapToObj(n -> catchThrowable(() -> controller.cambiaPassword(corpo, richiesta("192.0.2.3"),
                        new MockHttpServletResponse())))
                .toList();

        var esito = controller.cambiaPassword(corpo, richiesta("192.0.2.3"), new MockHttpServletResponse());

        assertThat(entroLaSoglia).as("entro la soglia il token si legge")
                .allSatisfy(errore -> assertThat(errore).isInstanceOf(LinkRecuperoNonValidoException.class));
        verify(recupero, times(SOGLIA)).cambiaPassword(anyString(), anyString());
        assertThat(esito).extracting(ResponseEntity::getStatusCode, ResponseEntity::getBody)
                .containsExactly(HttpStatus.TOO_MANY_REQUESTS, TROPPI_TENTATIVI);
    }

    private List<ResponseEntity<?>> verificheFinoAllaSoglia() {
        return IntStream.range(0, SOGLIA)
                .<ResponseEntity<?>>mapToObj(n -> controller.verificaLink(verifica(), richiesta("192.0.2.1")))
                .toList();
    }

    private static RecuperoPasswordController.VerificaLink verifica() {
        return new RecuperoPasswordController.VerificaLink("token-qualsiasi");
    }

    private static MockHttpServletRequest richiesta(String indirizzo) {
        var richiesta = new MockHttpServletRequest();
        richiesta.setRemoteAddr(indirizzo);
        return richiesta;
    }
}
