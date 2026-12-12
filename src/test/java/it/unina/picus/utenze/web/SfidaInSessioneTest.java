package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;

import it.unina.picus.utenze.interno.applicazione.SfidaPasskey;

@Tag("unit")
@DisplayName("Sfida della passkey conservata in sessione")
class SfidaInSessioneTest {

    private static final String ATTRIBUTO = "sfida";
    private static final SfidaPasskey SFIDA =
            new SfidaPasskey("{}", "{}", null, null, Instant.parse("2026-12-05T10:05:00Z"));
    private static final int CONCLUSIONI_CONTEMPORANEE = 16;
    private static final long ATTESA_MASSIMA_SECONDI = 10;

    @Test
    @DisplayName("La sfida conservata si preleva una volta sola")
    void laSfidaConservataSiPrelevaUnaVoltaSola() {
        MockHttpServletRequest richiesta = new MockHttpServletRequest();
        SfidaInSessione.conserva(richiesta, ATTRIBUTO, SFIDA);

        assertThat(SfidaInSessione.preleva(richiesta, ATTRIBUTO)).as("primo prelievo").isSameAs(SFIDA);
        assertThat(SfidaInSessione.preleva(richiesta, ATTRIBUTO)).as("secondo prelievo").isNull();
    }

    @Test
    @DisplayName("Senza sessione non c'è sfida")
    void senzaSessioneNonCeSfida() {
        assertThat(SfidaInSessione.preleva(new MockHttpServletRequest(), ATTRIBUTO)).isNull();
    }

    @Test
    @DisplayName("Un valore di altro tipo non è una sfida, e si toglie comunque dalla sessione")
    void unValoreDiAltroTipoNonESfidaEVieneComunqueTolto() {
        MockHttpSession sessione = new MockHttpSession();
        sessione.setAttribute(ATTRIBUTO, "non una sfida");
        MockHttpServletRequest richiesta = new MockHttpServletRequest();
        richiesta.setSession(sessione);

        assertThat(SfidaInSessione.preleva(richiesta, ATTRIBUTO)).isNull();
        assertThat(sessione.getAttribute(ATTRIBUTO)).as("attributo rimasto in sessione").isNull();
    }

    @Test
    @DisplayName("Con più conclusioni contemporanee solo una riceve la sfida")
    void conPiuConclusioniContemporaneeSoloUnaRiceveLaSfida() throws InterruptedException {
        MockHttpSession sessione = new MockHttpSession();
        sessione.setAttribute(ATTRIBUTO, SFIDA);
        // Le conclusioni partono insieme: ognuna attende che tutte siano pronte.
        CyclicBarrier via = new CyclicBarrier(CONCLUSIONI_CONTEMPORANEE);
        Callable<SfidaPasskey> conclusione = () -> {
            MockHttpServletRequest richiesta = new MockHttpServletRequest();
            richiesta.setSession(sessione);
            via.await();
            return SfidaInSessione.preleva(richiesta, ATTRIBUTO);
        };
        List<Future<SfidaPasskey>> esiti;
        try (ExecutorService pool = Executors.newFixedThreadPool(CONCLUSIONI_CONTEMPORANEE)) {
            esiti = pool.invokeAll(Collections.nCopies(CONCLUSIONI_CONTEMPORANEE, conclusione),
                    ATTESA_MASSIMA_SECONDI, TimeUnit.SECONDS);
        }

        assertThat(esiti).extracting(Future::resultNow).filteredOn(Objects::nonNull).containsExactly(SFIDA);
    }
}
