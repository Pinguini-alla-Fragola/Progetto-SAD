package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;

import it.unina.picus.utenze.interno.applicazione.SfidaPasskey;

@Tag("unit")
class SfidaInSessioneTest {

    private static final String ATTRIBUTO = "sfida";
    private static final SfidaPasskey SFIDA =
            new SfidaPasskey("{}", "{}", null, null, Instant.parse("2026-12-05T10:05:00Z"));

    @Test
    void laSfidaConservataSiPrelevaUnaVoltaSola() {
        MockHttpServletRequest richiesta = new MockHttpServletRequest();
        SfidaInSessione.conserva(richiesta, ATTRIBUTO, SFIDA);

        assertThat(SfidaInSessione.preleva(richiesta, ATTRIBUTO)).isSameAs(SFIDA);
        assertThat(SfidaInSessione.preleva(richiesta, ATTRIBUTO)).isNull();
    }

    @Test
    void senzaSessioneNonCeSfida() {
        assertThat(SfidaInSessione.preleva(new MockHttpServletRequest(), ATTRIBUTO)).isNull();
    }

    @Test
    void unValoreDiAltroTipoNonESfidaEVieneComunqueTolto() {
        MockHttpSession sessione = new MockHttpSession();
        sessione.setAttribute(ATTRIBUTO, "non una sfida");
        MockHttpServletRequest richiesta = new MockHttpServletRequest();
        richiesta.setSession(sessione);

        assertThat(SfidaInSessione.preleva(richiesta, ATTRIBUTO)).isNull();
        assertThat(sessione.getAttribute(ATTRIBUTO)).isNull();
    }

    @Test
    void conPiuConclusioniContemporaneeSoloUnaRiceveLaSfida() throws Exception {
        MockHttpSession sessione = new MockHttpSession();
        sessione.setAttribute(ATTRIBUTO, SFIDA);
        int richieste = 16;
        ExecutorService pool = Executors.newFixedThreadPool(richieste);
        CountDownLatch via = new CountDownLatch(1);
        List<Future<SfidaPasskey>> esiti = new ArrayList<>();
        try {
            for (int i = 0; i < richieste; i++) {
                esiti.add(pool.submit(() -> {
                    MockHttpServletRequest richiesta = new MockHttpServletRequest();
                    richiesta.setSession(sessione);
                    via.await();
                    return SfidaInSessione.preleva(richiesta, ATTRIBUTO);
                }));
            }
            via.countDown();
            long ottenute = 0;
            for (Future<SfidaPasskey> esito : esiti) {
                if (esito.get(10, TimeUnit.SECONDS) != null) {
                    ottenute++;
                }
            }
            assertThat(ottenute).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }
}
