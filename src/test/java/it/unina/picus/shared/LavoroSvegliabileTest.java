package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
        // Il contatore vale per tutta la JVM, anche per i contesti Spring in cache: si aspetta la quiete invece di
        // pretendere zero giri in questo istante, e si fallisce solo se un giro resta davvero in corso.
        DatiSintetici.attendiQuiete();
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
    void sveglieRiunite() {
        GiriAMano esecuzioni = new GiriAMano();
        AtomicInteger giri = new AtomicInteger();
        AtomicInteger insieme = new AtomicInteger();
        AtomicInteger massimoInsieme = new AtomicInteger();
        AtomicInteger partitiDuranteIlPrimo = new AtomicInteger();
        lavoro = new LavoroSvegliabile("prova", () -> {
            massimoInsieme.accumulateAndGet(insieme.incrementAndGet(), Math::max);
            if (giri.incrementAndGet() == 1) {
                for (int i = 0; i < 20; i++) {
                    lavoro.sveglia();
                }
                partitiDuranteIlPrimo.set(esecuzioni.inAttesa());
            }
            insieme.decrementAndGet();
            return false;
        }, esecuzioni);

        lavoro.sveglia();
        esecuzioni.eseguiTutti();

        assertThat(partitiDuranteIlPrimo).hasValue(0);
        assertThat(esecuzioni.eseguiti()).isEqualTo(1);
        assertThat(giri).hasValue(2);
        assertThat(massimoInsieme).hasValue(1);
        assertThat(lavoro.fermo()).isTrue();
    }

    @Test
    @DisplayName("Un giro fermo al limite di righe ne fa partire subito un altro, finché la coda è vuota")
    void codaSvuotataSenzaAltreSveglie() {
        GiriAMano esecuzioni = new GiriAMano();
        AtomicInteger righe = new AtomicInteger(120);
        AtomicInteger giri = new AtomicInteger();
        lavoro = new LavoroSvegliabile("prova", () -> {
            giri.incrementAndGet();
            int trattate = Math.min(50, righe.get());
            righe.addAndGet(-trattate);
            return trattate == 50;
        }, esecuzioni);

        lavoro.sveglia();
        esecuzioni.eseguiTutti();

        assertThat(righe).hasValue(0);
        assertThat(giri).hasValue(3);
        assertThat(esecuzioni.eseguiti()).isEqualTo(1);
        assertThat(lavoro.fermo()).isTrue();
    }

    @Test
    @DisplayName("Un giro che fallisce non ferma le sveglie successive")
    void erroreNonFermaLeSveglie() {
        GiriAMano esecuzioni = new GiriAMano();
        AtomicInteger giri = new AtomicInteger();
        lavoro = new LavoroSvegliabile("prova", () -> {
            if (giri.incrementAndGet() == 1) {
                throw new IllegalStateException("database non raggiungibile");
            }
            return false;
        }, esecuzioni);

        lavoro.sveglia();
        esecuzioni.eseguiTutti();

        assertThat(giri).hasValue(1);
        assertThat(lavoro.fermo()).isTrue();

        lavoro.sveglia();
        esecuzioni.eseguiTutti();

        assertThat(giri).hasValue(2);
        assertThat(esecuzioni.eseguiti()).isEqualTo(2);
        assertThat(lavoro.fermo()).isTrue();
    }

    @Test
    @DisplayName("Dopo la chiusura le sveglie non fanno partire altri giri")
    void chiusoNonParte() {
        AtomicInteger giri = new AtomicInteger();
        lavoro = new LavoroSvegliabile("prova", () -> giri.incrementAndGet() < 0);

        lavoro.chiudi();
        lavoro.sveglia();

        // Una sveglia accettata lascia il lavoro in corso finché il giro non ha contato: se è fermo e non ha
        // contato, la sveglia è stata rifiutata e nessun giro può partire più tardi.
        assertThat(lavoro.fermo()).isTrue();
        assertThat(giri).hasValue(0);
    }

    @Test
    @DisplayName("Un giro in corso tiene il lavoro fuori dalla quiete che i test aspettano prima di svuotare")
    void giroInCorsoVisibileAiTest() {
        GiriAMano esecuzioni = new GiriAMano();
        AtomicBoolean quieteDuranteIlGiro = new AtomicBoolean(true);
        AtomicBoolean fermoDuranteIlGiro = new AtomicBoolean(true);
        lavoro = new LavoroSvegliabile("prova", () -> {
            quieteDuranteIlGiro.set(LavoroSvegliabile.nessunGiroInCorso());
            fermoDuranteIlGiro.set(lavoro.fermo());
            return false;
        }, esecuzioni);

        lavoro.sveglia();
        boolean fermoInAttesa = lavoro.fermo();
        esecuzioni.eseguiTutti();

        assertThat(fermoInAttesa).isFalse();
        assertThat(fermoDuranteIlGiro).isFalse();
        assertThat(quieteDuranteIlGiro).isFalse();
        assertThat(lavoro.fermo()).isTrue();
    }

    @Test
    @DisplayName("Un giro ancora in attesa alla chiusura non resta contato fra i giri in corso")
    void giroInAttesaAllaChiusura() {
        GiriAMano esecuzioni = new GiriAMano();
        AtomicInteger giri = new AtomicInteger();
        lavoro = new LavoroSvegliabile("prova", () -> giri.incrementAndGet() < 0, esecuzioni);

        lavoro.sveglia();
        lavoro.sveglia();
        assertThat(LavoroSvegliabile.nessunGiroInCorso()).as("giro accettato e in attesa").isFalse();
        lavoro.chiudi();

        assertThat(esecuzioni.inAttesa()).isZero();
        assertThat(giri).hasValue(1);
        DatiSintetici.attendiQuiete();
        lavoro = null;
    }

    @Test
    @DisplayName("Un giro mai partito e scartato alla chiusura non resta contato fra i giri in corso")
    void giroScartatoAllaChiusura() {
        GiriAMano esecuzioni = GiriAMano.cheScartaAllaChiusura();
        AtomicInteger giri = new AtomicInteger();
        lavoro = new LavoroSvegliabile("prova", () -> giri.incrementAndGet() < 0, esecuzioni);

        lavoro.sveglia();
        assertThat(LavoroSvegliabile.nessunGiroInCorso()).as("giro accettato e in attesa").isFalse();
        lavoro.chiudi();

        assertThat(giri).as("il giro non è mai partito").hasValue(0);
        DatiSintetici.attendiQuiete();
        lavoro = null;
    }

    /**
     * Esecutore che tiene i giri da parte e li esegue nel thread del test quando il test lo chiede. Alla chiusura li
     * esegue, oppure, come un esecutore con una coda, li scarta e li restituisce da {@code shutdownNow()}.
     */
    private static final class GiriAMano extends AbstractExecutorService {

        private final Queue<Runnable> inAttesa = new ArrayDeque<>();
        private final boolean eseguiAllaChiusura;
        private int eseguiti;
        private boolean chiuso;

        GiriAMano() {
            this(true);
        }

        private GiriAMano(boolean eseguiAllaChiusura) {
            this.eseguiAllaChiusura = eseguiAllaChiusura;
        }

        static GiriAMano cheScartaAllaChiusura() {
            return new GiriAMano(false);
        }

        @Override
        public void execute(Runnable compito) {
            if (chiuso) {
                throw new RejectedExecutionException("esecutore chiuso");
            }
            inAttesa.add(compito);
        }

        void eseguiTutti() {
            Runnable compito;
            while ((compito = inAttesa.poll()) != null) {
                eseguiti++;
                compito.run();
            }
        }

        int inAttesa() {
            return inAttesa.size();
        }

        int eseguiti() {
            return eseguiti;
        }

        /** Chiude ed esegue i giri rimasti, se richiesto: a esecutore chiuso ogni giro fa un solo passaggio. */
        @Override
        public void shutdown() {
            chiuso = true;
            if (eseguiAllaChiusura) {
                eseguiTutti();
            }
        }

        @Override
        public List<Runnable> shutdownNow() {
            shutdown();
            List<Runnable> scartati = List.copyOf(inAttesa);
            inAttesa.clear();
            return scartati;
        }

        @Override
        public boolean isShutdown() {
            return chiuso;
        }

        @Override
        public boolean isTerminated() {
            return chiuso && inAttesa.isEmpty();
        }

        @Override
        public boolean awaitTermination(long attesa, TimeUnit unita) {
            return isTerminated();
        }
    }
}
