package it.unina.picus.rendicontazioneremota.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import it.unina.picus.rendicontazioneremota.interno.applicazione.CodaEventi.Conteggi;
import it.unina.picus.rendicontazioneremota.interno.applicazione.StatoRendicontazione.Stato;

@Tag("unit")
@DisplayName("Stato della rendicontazione per la pagina di stato")
class StatoRendicontazioneTest {

    private static final Instant ORA = Instant.parse("2026-12-12T01:00:00Z");

    private final AtomicBoolean pronto = new AtomicBoolean(true);
    private final AtomicReference<Optional<Conteggi>> conteggi = new AtomicReference<>(Optional.of(new Conteggi(0, 0)));
    private final AtomicReference<Instant> adesso = new AtomicReference<>(ORA);

    @Test
    @DisplayName("Con la rendicontazione locale è sempre operativa, anche senza servizio né broker")
    void locale() {
        assertThat(stato(false).attuale()).isEqualTo(Stato.UP);
    }

    @Test
    @DisplayName("Servizio non pronto: non disponibile, con 503")
    void servizioGiu() {
        pronto.set(false);

        assertThat(stato(true).attuale()).isEqualTo(Stato.DOWN);
        assertThat(Stato.DOWN.codiceHttp()).isEqualTo(503);
    }

    @Test
    @DisplayName("Messaggi pronti da più di 2 minuti o scartati: rallentata, con 429; la coda vuota la riporta "
            + "operativa")
    void avvisiInRitardo() {
        StatoRendicontazione stato = stato(true);
        assertThat(stato.attuale()).isEqualTo(Stato.UP);

        conteggi.set(Optional.of(new Conteggi(3, 0)));
        assertThat(stato.attuale()).isEqualTo(Stato.UP);
        adesso.set(ORA.plus(Duration.ofSeconds(119)));
        assertThat(stato.attuale()).isEqualTo(Stato.UP);
        adesso.set(ORA.plus(Duration.ofMinutes(2)));
        assertThat(stato.attuale()).isEqualTo(Stato.DEGRADATO);
        assertThat(Stato.DEGRADATO.codiceHttp()).isEqualTo(429);

        conteggi.set(Optional.of(new Conteggi(0, 0)));
        assertThat(stato.attuale()).isEqualTo(Stato.UP);

        conteggi.set(Optional.of(new Conteggi(0, 1)));
        assertThat(stato.attuale()).isEqualTo(Stato.DEGRADATO);
    }

    @Test
    @DisplayName("Broker irraggiungibile: gli avvisi non arrivano, rallentata")
    void brokerGiu() {
        conteggi.set(Optional.empty());

        assertThat(stato(true).attuale()).isEqualTo(Stato.DEGRADATO);
    }

    private StatoRendicontazione stato(boolean remota) {
        ImpostazioniRendicontazione impostazioni = new ImpostazioniRendicontazione(remota, "http://servizio:8081",
                false, Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(60));
        StaticListableBeanFactory fabbrica = new StaticListableBeanFactory();
        fabbrica.addBean("servizio", new ServizioRendicontazione() {
            @Override
            public RispostaInoltrata invia(RichiestaInoltrata richiesta, Duration attesa) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean pronto() {
                return pronto.get();
            }
        });
        fabbrica.addBean("coda", (CodaEventi) conteggi::get);
        Clock orologio = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zona) {
                return this;
            }

            @Override
            public Instant instant() {
                return adesso.get();
            }
        };
        return new StatoRendicontazione(impostazioni, fabbrica.getBeanProvider(ServizioRendicontazione.class),
                fabbrica.getBeanProvider(CodaEventi.class), orologio);
    }
}
