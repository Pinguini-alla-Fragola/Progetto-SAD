package it.unina.picus.agenti.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.FilterChain;

@DisplayName("Assistenti AI: posti delle richieste OAuth")
@Tag("unit")
@Tag("task-603")
class LimiteRichiesteOAuthTest {

    private final LimiteRichiesteOAuth limite = new LimiteRichiesteOAuth(
            Clock.fixed(Instant.parse("2026-12-13T09:00:00Z"), ZoneOffset.UTC));

    @Test
    @DisplayName("Venti richieste lente da cinque indirizzi non fermano un sesto; ogni indirizzo resta a quattro")
    void richiesteLente() throws Exception {
        CountDownLatch entrate = new CountDownLatch(20);
        CountDownLatch riprendi = new CountDownLatch(1);
        FilterChain lenta = (richiesta, risposta) -> {
            entrate.countDown();
            try {
                riprendi.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        try (var esecutore = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<MockHttpServletResponse>> lente = new ArrayList<>();
            try {
                for (int i = 0; i < 20; i++) {
                    String indirizzo = "203.0.113." + (1 + i % 5);
                    lente.add(esecutore.submit(() -> chiama(indirizzo, lenta)));
                }
                assertThat(entrate.await(15, TimeUnit.SECONDS)).as("venti richieste in corso").isTrue();

                assertThat(chiama("203.0.113.6", (richiesta, risposta) -> { }).getStatus()).isEqualTo(200);
                MockHttpServletResponse quinta = chiama("203.0.113.1", (richiesta, risposta) -> { });
                assertThat(quinta.getStatus()).isEqualTo(429);
                assertThat(quinta.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
            } finally {
                riprendi.countDown();
            }
            for (Future<MockHttpServletResponse> richiesta : lente) {
                assertThat(richiesta.get(15, TimeUnit.SECONDS).getStatus()).isEqualTo(200);
            }
        }
    }

    private MockHttpServletResponse chiama(String indirizzo, FilterChain catena) throws Exception {
        MockHttpServletRequest richiesta = new MockHttpServletRequest("POST", "/oauth2/token");
        richiesta.setRemoteAddr(indirizzo);
        MockHttpServletResponse risposta = new MockHttpServletResponse();
        limite.doFilter(richiesta, risposta, catena);
        return risposta;
    }
}
