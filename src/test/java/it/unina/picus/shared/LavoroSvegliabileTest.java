package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
@DisplayName("Lavoro svegliato da chi accoda: un giro alla volta, sveglie riunite")
class LavoroSvegliabileTest {

    private LavoroSvegliabile lavoro;

    @AfterEach
    void chiudi() {
        if (lavoro != null) {
            lavoro.chiudi();
        }
    }

    @Test
    @DisplayName("Una sveglia fa partire un giro su un thread virtuale con il nome del lavoro")
    void giroSuThreadVirtuale() throws InterruptedException {
        AtomicReference<Thread> thread = new AtomicReference<>();
        CountDownLatch fatto = new CountDownLatch(1);
        lavoro = new LavoroSvegliabile("prova", () -> {
            thread.set(Thread.currentThread());
            fatto.countDown();
            return false;
        });

        lavoro.sveglia();

        assertThat(fatto.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(thread.get().isVirtual()).isTrue();
        assertThat(thread.get().getName()).startsWith("prova-");
    }

    @Test
    @DisplayName("Le sveglie che arrivano durante un giro ne chiedono uno solo in più, mai due insieme")
    void sveglieRiunite() throws InterruptedException {
        CountDownLatch primoIniziato = new CountDownLatch(1);
        CountDownLatch sblocca = new CountDownLatch(1);
        CountDownLatch secondoFinito = new CountDownLatch(1);
        AtomicInteger giri = new AtomicInteger();
        AtomicInteger insieme = new AtomicInteger();
        AtomicInteger massimoInsieme = new AtomicInteger();
        lavoro = new LavoroSvegliabile("prova", () -> {
            massimoInsieme.accumulateAndGet(insieme.incrementAndGet(), Math::max);
            int giro = giri.incrementAndGet();
            if (giro == 1) {
                primoIniziato.countDown();
                attendi(sblocca);
            }
            insieme.decrementAndGet();
            if (giro == 2) {
                secondoFinito.countDown();
            }
            return false;
        });

        lavoro.sveglia();
        assertThat(primoIniziato.await(2, TimeUnit.SECONDS)).isTrue();
        for (int i = 0; i < 20; i++) {
            lavoro.sveglia();
        }
        sblocca.countDown();

        assertThat(secondoFinito.await(2, TimeUnit.SECONDS)).isTrue();
        Thread.sleep(200);
        assertThat(giri).hasValue(2);
        assertThat(massimoInsieme).hasValue(1);
    }

    @Test
    @DisplayName("Un giro fermo al limite di righe ne fa partire subito un altro, finché la coda è vuota")
    void codaSvuotataSenzaAltreSveglie() throws InterruptedException {
        AtomicInteger righe = new AtomicInteger(120);
        AtomicInteger giri = new AtomicInteger();
        CountDownLatch vuota = new CountDownLatch(1);
        lavoro = new LavoroSvegliabile("prova", () -> {
            giri.incrementAndGet();
            int trattate = Math.min(50, righe.get());
            if (righe.addAndGet(-trattate) == 0) {
                vuota.countDown();
            }
            return trattate == 50;
        });

        lavoro.sveglia();

        assertThat(vuota.await(2, TimeUnit.SECONDS)).isTrue();
        Thread.sleep(200);
        assertThat(giri).hasValue(3);
    }

    @Test
    @DisplayName("Un giro che fallisce non ferma le sveglie successive")
    void erroreNonFermaLeSveglie() throws InterruptedException {
        AtomicInteger giri = new AtomicInteger();
        CountDownLatch secondo = new CountDownLatch(2);
        lavoro = new LavoroSvegliabile("prova", () -> {
            int giro = giri.incrementAndGet();
            secondo.countDown();
            if (giro == 1) {
                throw new IllegalStateException("database non raggiungibile");
            }
            return false;
        });

        lavoro.sveglia();
        attendiCheSiFermi(giri, 1);
        lavoro.sveglia();

        assertThat(secondo.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(giri).hasValue(2);
    }

    @Test
    @DisplayName("Dopo la chiusura le sveglie non fanno partire altri giri")
    void chiusoNonParte() throws InterruptedException {
        AtomicInteger giri = new AtomicInteger();
        lavoro = new LavoroSvegliabile("prova", () -> giri.incrementAndGet() < 0);

        lavoro.chiudi();
        lavoro.sveglia();

        Thread.sleep(200);
        assertThat(giri).hasValue(0);
    }

    private static void attendi(CountDownLatch segnale) {
        try {
            assertThat(segnale.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException interrotto) {
            Thread.currentThread().interrupt();
        }
    }

    /** Il primo giro è finito e il lavoro è di nuovo fermo, così la sveglia successiva parte da capo. */
    private static void attendiCheSiFermi(AtomicInteger giri, int attesi) throws InterruptedException {
        long fine = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (giri.get() < attesi && System.nanoTime() < fine) {
            Thread.sleep(10);
        }
        Thread.sleep(50);
    }
}
