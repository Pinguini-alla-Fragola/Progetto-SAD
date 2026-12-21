package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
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
import org.springframework.ui.ExtendedModelMap;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService;

/** Verifica dei link di attivazione limitata per indirizzo IP, prima di qualsiasi lettura del token. */
@Tag("unit")
@DisplayName("Limite per IP sull'uso dei link di attivazione")
class AttivazioneLimiteTest {

    private static final Clock OROLOGIO = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);
    private static final int SOGLIA = 2;
    private static final String INDIRIZZO = "192.0.2.1";
    private static final String ALTRO_INDIRIZZO = "192.0.2.2";

    private final AttivazioneUtenzaService attivazione = mock(AttivazioneUtenzaService.class);
    private final AttivazioneController controller = new AttivazioneController(attivazione,
            new ConfigurazioneLimitatori().limitatoreUsoLinkAttivazione(OROLOGIO, SOGLIA));
    private final AttivazioneController.VerificaLink corpo = new AttivazioneController.VerificaLink("token-qualsiasi");

    @Test
    @DisplayName("Fino alla soglia la verifica del link risponde normalmente")
    void verificheEntroLaSoglia() {
        assertThat(verificheFinoAllaSoglia()).allSatisfy(esito -> assertThat(esito)
                .extracting(ResponseEntity::getStatusCode, ResponseEntity::getBody)
                .containsExactly(HttpStatus.OK, AttivazioneController.EsitoVerifica.NON_VALIDO));
    }

    @Test
    @DisplayName("Oltre la soglia la verifica del link risponde 429 senza dire se il link è valido")
    void verificaDelLinkLimitata() {
        verificheFinoAllaSoglia();

        var esito = controller.verificaLink(corpo, richiesta(INDIRIZZO));

        assertThat(esito).extracting(ResponseEntity::getStatusCode, ResponseEntity::getBody).containsExactly(
                HttpStatus.TOO_MANY_REQUESTS,
                new ErroreApi("TOO_MANY_REQUESTS", AttivazioneController.MESSAGGIO_TROPPI_TENTATIVI, Map.of()));
    }

    @Test
    @DisplayName("Un altro indirizzo ha il suo limite e la pagina per chiedere un nuovo link resta raggiungibile")
    void altroIndirizzoEPaginaRaggiungibili() {
        verificheFinoAllaSoglia();

        assertThat(controller.verificaLink(corpo, richiesta(ALTRO_INDIRIZZO)).getStatusCode())
                .as("un altro indirizzo ha il suo limite").isEqualTo(HttpStatus.OK);
        assertThat(new AttivazioneViewController().mostraPaginaAttivazione(new ExtendedModelMap()))
                .as("la pagina con la richiesta di un nuovo link resta raggiungibile").isEqualTo("credenziali");
    }

    @Test
    @DisplayName("Verifiche e attivazioni condividono la soglia: oltre, la conferma risponde 429 prima di leggere il token")
    void confermaLimitata() {
        var scelta = new AttivazioneController.RichiestaAttivazione("token-qualsiasi", "Password-sintetica-1", true, "1");
        controller.verificaLink(corpo, richiesta(INDIRIZZO));
        assertThat(controller.confermaAttivazione(scelta, richiesta(INDIRIZZO)).getStatusCode())
                .as("entro la soglia").isEqualTo(HttpStatus.OK);

        var esito = controller.confermaAttivazione(scelta, richiesta(INDIRIZZO));

        assertThat(esito).extracting(ResponseEntity::getStatusCode, ResponseEntity::getBody).containsExactly(
                HttpStatus.TOO_MANY_REQUESTS,
                new ErroreApi("TOO_MANY_REQUESTS", AttivazioneController.MESSAGGIO_TROPPI_TENTATIVI, Map.of()));
        verify(attivazione, times(1)).attivaAccount(anyString(), anyString(), any());
        assertThat(controller.confermaAttivazione(scelta, richiesta(ALTRO_INDIRIZZO)).getStatusCode())
                .as("un altro indirizzo ha il suo limite").isEqualTo(HttpStatus.OK);
    }

    private List<ResponseEntity<?>> verificheFinoAllaSoglia() {
        return IntStream.range(0, SOGLIA)
                .<ResponseEntity<?>>mapToObj(n -> controller.verificaLink(corpo, richiesta(INDIRIZZO)))
                .toList();
    }

    private static MockHttpServletRequest richiesta(String indirizzo) {
        var richiesta = new MockHttpServletRequest();
        richiesta.setRemoteAddr(indirizzo);
        return richiesta;
    }
}
