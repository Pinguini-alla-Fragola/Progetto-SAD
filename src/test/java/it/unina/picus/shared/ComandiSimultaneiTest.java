package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
@DisplayName("Comandi simultanei: risultati in ordine e attesa limitata anche con un comando bloccato")
class ComandiSimultaneiTest {

    private static final Duration LIMITE = Duration.ofMillis(300);
    private static final Duration CHIUSURA = Duration.ofMillis(300);

    @Test
    @DisplayName("I risultati seguono l'ordine degli argomenti")
    void risultatiInOrdine() throws Exception {
        assertThat(ComandiSimultanei.esegui(LIMITE, CHIUSURA, () -> "primo", () -> "secondo"))
                .containsExactly("primo", "secondo");
    }

    @Test
    @DisplayName("Un comando che ignora l'interruzione fa fallire la prova entro limite e chiusura, "
            + "prima dello sblocco esterno")
    void comandoCheNonRisponde() throws Exception {
        var sblocco = new CountDownLatch(1);
        var lavoratore = new Thread[1];
        long inizio = System.nanoTime();
        try {
            assertThatThrownBy(() -> ComandiSimultanei.esegui(LIMITE, CHIUSURA, () -> "pronto", () -> {
                lavoratore[0] = Thread.currentThread();
                attendiIgnorandoInterruzioni(sblocco);
                return "tardi";
            })).isInstanceOf(AssertionError.class).hasMessageContaining("non sono terminati");
            long trascorsi = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inizio);
            assertThat(trascorsi).isGreaterThanOrEqualTo(LIMITE.toMillis())
                    .isLessThan(LIMITE.plus(CHIUSURA).toMillis() + 2_000);
            assertThat(sblocco.getCount()).as("lo sblocco esterno non è ancora avvenuto").isOne();
            assertThat(lavoratore[0].isDaemon()).as("il comando bloccato non trattiene la JVM").isTrue();
        } finally {
            sblocco.countDown();
        }
    }

    private static void attendiIgnorandoInterruzioni(CountDownLatch sblocco) {
        boolean interrotto = false;
        while (sblocco.getCount() > 0) {
            try {
                sblocco.await();
            } catch (InterruptedException e) {
                interrotto = true;
            }
        }
        if (interrotto) {
            Thread.currentThread().interrupt();
        }
    }
}
