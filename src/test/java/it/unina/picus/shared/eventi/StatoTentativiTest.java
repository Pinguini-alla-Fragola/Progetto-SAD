package it.unina.picus.shared.eventi;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Stato dei tentativi del relay: contatore e scadenza cambiano insieme, con attese 1, 2, 4… fino a un minuto. */
@Tag("unit")
@DisplayName("Eventi: stato dei tentativi del relay")
class StatoTentativiTest {

    private static final Instant ORA = Instant.parse("2026-12-12T01:00:00Z");

    @Test
    @DisplayName("Stato iniziale: nessun fallimento, nessuna attesa")
    void iniziale() {
        assertThat(StatoTentativi.INIZIALE.fallimentiDiFila()).isZero();
        assertThat(StatoTentativi.INIZIALE.inAttesa(ORA)).isFalse();
    }

    @Test
    @DisplayName("Ogni fallimento incrementa il contatore e fissa la scadenza con l'attesa raddoppiata")
    void incremento() {
        StatoTentativi primo = StatoTentativi.INIZIALE.dopoFallimento(ORA);
        assertThat(primo).isEqualTo(new StatoTentativi(1, ORA.plusSeconds(1)));

        StatoTentativi secondo = primo.dopoFallimento(ORA.plusSeconds(1));
        assertThat(secondo).isEqualTo(new StatoTentativi(2, ORA.plusSeconds(3)));
        assertThat(secondo.attesa()).isEqualTo(Duration.ofSeconds(2));

        StatoTentativi terzo = secondo.dopoFallimento(ORA.plusSeconds(3));
        assertThat(terzo).isEqualTo(new StatoTentativi(3, ORA.plusSeconds(7)));
    }

    @Test
    @DisplayName("Attesa: vera prima della scadenza, finita alla scadenza")
    void attesa() {
        StatoTentativi stato = StatoTentativi.INIZIALE.dopoFallimento(ORA).dopoFallimento(ORA);

        assertThat(stato.inAttesa(ORA)).isTrue();
        assertThat(stato.inAttesa(ORA.plusMillis(1_999))).isTrue();
        assertThat(stato.inAttesa(ORA.plusSeconds(2))).isFalse();
    }

    @Test
    @DisplayName("Attese di 1, 2, 4, 8 secondi e poi al massimo un minuto")
    void attese() {
        assertThat(StatoTentativi.attesaDopo(1)).isEqualTo(Duration.ofSeconds(1));
        assertThat(StatoTentativi.attesaDopo(2)).isEqualTo(Duration.ofSeconds(2));
        assertThat(StatoTentativi.attesaDopo(4)).isEqualTo(Duration.ofSeconds(8));
        assertThat(StatoTentativi.attesaDopo(6)).isEqualTo(Duration.ofSeconds(32));
        assertThat(StatoTentativi.attesaDopo(7)).isEqualTo(Duration.ofSeconds(60));
        assertThat(StatoTentativi.attesaDopo(20)).isEqualTo(Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("Fallimenti concorrenti sullo stesso riferimento: nessun incremento perso, scadenza coerente")
    void fallimentiConcorrenti() throws Exception {
        AtomicReference<StatoTentativi> tentativi = new AtomicReference<>(StatoTentativi.INIZIALE);
        int fallimenti = 64;
        CountDownLatch partenza = new CountDownLatch(1);
        List<Future<?>> esiti = new ArrayList<>();
        try (ExecutorService esecutore = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < fallimenti; i++) {
                esiti.add(esecutore.submit(() -> {
                    partenza.await();
                    return tentativi.updateAndGet(stato -> stato.dopoFallimento(ORA));
                }));
            }
            partenza.countDown();
            for (Future<?> esito : esiti) {
                esito.get(10, TimeUnit.SECONDS);
            }
        }

        StatoTentativi finale = tentativi.get();
        assertThat(finale.fallimentiDiFila()).isEqualTo(fallimenti);
        assertThat(finale.nonPrimaDi()).isEqualTo(ORA.plus(StatoTentativi.attesaDopo(fallimenti)));
    }
}
