package it.unina.picus.richieste.web;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Orologio fisso dei test della #327 sulla conferma dell'accordo, importato da AccordoSenzaFasceBlackBoxTest e da
 * AccordiConfermatiIntegrazioneTest.
 *
 * La conferma confronta la data dell'appuntamento con l'istante dell'orologio del contesto: con Clock.systemUTC()
 * i casi positivi, che usano date fisse del 2030, fallirebbero appena quelle date fossero passate. Con l'orologio
 * fermo a ADESSO le date restano future per sempre e gli istanti attesi restano scritti in chiaro, compresi quelli
 * dei cambi d'ora del 2030.
 *
 * Le due suite importano la stessa configurazione, quindi condividono lo stesso contesto Spring.
 */
@TestConfiguration(proxyBeanMethods = false)
class OrologioAccordiDiProva {

    /** L'adesso dei test: precede tutte le date degli accordi usate nelle due suite. */
    static final Instant ADESSO = Instant.parse("2030-03-01T09:00:00Z");

    /** Prevale sull'orologio di ConfigurazioneTempo. */
    @Bean
    @Primary
    Clock orologioAccordiDiProva() {
        return Clock.fixed(ADESSO, ZoneOffset.UTC);
    }
}
