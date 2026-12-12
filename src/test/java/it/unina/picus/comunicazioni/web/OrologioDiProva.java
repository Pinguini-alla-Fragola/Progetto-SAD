package it.unina.picus.comunicazioni.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Orologio di prova della suite #261: sostituisce, nel solo contesto della suite, il bean pubblico {@link Clock} di
 * {@code shared.ConfigurazioneTempo}, da cui PICUS ricava l'istante di invio, la disponibilità degli avvisi in coda e
 * le attese fra i tentativi. Scorre con l'orologio di sistema e va solo avanti: il test lo {@linkplain #avanza
 * avanza} per attraversare le attese di 1, 2, 4 e 8 minuti senza aspettarle. Le attese restano quelle del servizio.
 *
 * <p>Parte già avanti di {@link #ANTICIPO_INIZIALE}: gli avvisi della suite nascono disponibili in un istante che,
 * per gli altri contesti dello stesso database (con l'orologio di sistema), è ancora futuro. Così il loro lavoro
 * periodico, con la posta simulata, non li prende e non li segna {@code SIMULATO}.</p>
 */
final class OrologioDiProva extends Clock {

    /** Vantaggio iniziale sull'orologio di sistema: più lungo dell'intera esecuzione della suite. */
    static final Duration ANTICIPO_INIZIALE = Duration.ofHours(6);

    /** Configurazione importata dalla suite: preferita al bean {@code clock} dell'applicazione. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Configurazione {

        @Bean
        @Primary
        OrologioDiProva orologioDiProva() {
            return new OrologioDiProva(Clock.systemUTC(), new AtomicReference<>(ANTICIPO_INIZIALE));
        }
    }

    private final Clock sistema;
    private final AtomicReference<Duration> anticipo;

    private OrologioDiProva(Clock sistema, AtomicReference<Duration> anticipo) {
        this.sistema = sistema;
        this.anticipo = anticipo;
    }

    /**
     * Porta avanti l'orologio.
     *
     * @param durata di quanto avanzare, positiva
     */
    void avanza(Duration durata) {
        if (durata.isNegative() || durata.isZero()) {
            throw new IllegalArgumentException("l'orologio di prova va solo avanti");
        }
        anticipo.accumulateAndGet(durata, Duration::plus);
    }

    @Override
    public Instant instant() {
        return sistema.instant().plus(anticipo.get());
    }

    @Override
    public ZoneId getZone() {
        return sistema.getZone();
    }

    /** Stesso anticipo, condiviso: avanzare l'orologio sposta anche le sue copie con un altro fuso. */
    @Override
    public Clock withZone(ZoneId zona) {
        return new OrologioDiProva(sistema.withZone(zona), anticipo);
    }
}
