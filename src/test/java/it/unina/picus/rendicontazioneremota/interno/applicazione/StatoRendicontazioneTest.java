package it.unina.picus.rendicontazioneremota.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    private final Clock orologio = new Clock() {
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
    private final AvanzamentoConsumo avanzamento = new AvanzamentoConsumo(orologio);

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
    @DisplayName("Coda che nessuno legge: 429 quando i messaggi pronti hanno 2 minuti dalla prima lettura che li "
            + "trova; la coda vuota la riporta operativa")
    void codaBloccata() {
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
    }

    @Test
    @DisplayName("Consumatore fermo da un'ora e un messaggio appena arrivato: l'età si conta dalla prima lettura che lo "
            + "trova, non dall'ultimo messaggio elaborato")
    void codaFermaDaTempo() {
        StatoRendicontazione stato = stato(true);
        avanzamento.elabora(ORA, () -> { });
        adesso.set(ORA.plus(Duration.ofHours(1)));

        conteggi.set(Optional.of(new Conteggi(1, 0)));
        assertThat(stato.attuale()).isEqualTo(Stato.UP);
        adesso.set(ORA.plus(Duration.ofHours(1)).plus(Duration.ofMinutes(2)));
        assertThat(stato.attuale()).isEqualTo(Stato.DEGRADATO);
    }

    @Test
    @DisplayName("Traffico continuo smaltito: ogni lettura trova un messaggio appena arrivato, ma il consumatore avanza "
            + "e la rendicontazione resta operativa per 10 minuti")
    void trafficoContinuoSmaltito() {
        StatoRendicontazione stato = stato(true);
        for (int lettura = 0; lettura <= 30; lettura++) {
            Instant istante = ORA.plus(Duration.ofSeconds(20L * lettura));
            adesso.set(istante.minusSeconds(1));
            avanzamento.elabora(istante.minusSeconds(2), () -> { });
            adesso.set(istante);
            conteggi.set(Optional.of(new Conteggi(1, 0)));

            assertThat(stato.attuale()).as("lettura dopo %s s", 20L * lettura).isEqualTo(Stato.UP);
        }
    }

    @Test
    @DisplayName("Lettura durante l'elaborazione di un messaggio appena prodotto: operativa")
    void letturaDuranteElaborazione() {
        StatoRendicontazione stato = stato(true);
        conteggi.set(Optional.of(new Conteggi(2, 0)));
        AtomicReference<Stato> letto = new AtomicReference<>();

        avanzamento.elabora(ORA.minusSeconds(1), () -> letto.set(stato.attuale()));

        assertThat(letto).hasValue(Stato.UP);
    }

    @Test
    @DisplayName("Messaggio fermo in elaborazione: 429 quando ha 2 minuti dalla produzione, anche con la coda senza "
            + "messaggi pronti")
    void messaggioFermoInElaborazione() {
        StatoRendicontazione stato = stato(true);
        AtomicReference<Stato> prima = new AtomicReference<>();
        AtomicReference<Stato> dopo = new AtomicReference<>();

        avanzamento.elabora(ORA, () -> {
            adesso.set(ORA.plus(Duration.ofSeconds(119)));
            prima.set(stato.attuale());
            adesso.set(ORA.plus(Duration.ofMinutes(2)));
            dopo.set(stato.attuale());
        });

        assertThat(prima).hasValue(Stato.UP);
        assertThat(dopo).hasValue(Stato.DEGRADATO);
        assertThat(stato.attuale()).isEqualTo(Stato.UP);
    }

    @Test
    @DisplayName("Consumatore che avanza ma elabora messaggi prodotti 3 minuti prima: gli avvisi sono in ritardo, 429")
    void consumatoreInRitardo() {
        StatoRendicontazione stato = stato(true);
        conteggi.set(Optional.of(new Conteggi(40, 0)));
        avanzamento.elabora(ORA.minus(Duration.ofMinutes(3)), () -> { });
        AtomicReference<Stato> letto = new AtomicReference<>();

        avanzamento.elabora(ORA.minus(Duration.ofMinutes(3)), () -> letto.set(stato.attuale()));

        assertThat(letto).hasValue(Stato.DEGRADATO);
    }

    @Test
    @DisplayName("Un'elaborazione fallita arriva al chiamante e non conta come avanzamento")
    void elaborazioneFallita() {
        avanzamento.elabora(ORA, () -> { });
        adesso.set(ORA.plusSeconds(30));

        assertThatThrownBy(() -> avanzamento.elabora(ORA, () -> {
            throw new IllegalStateException("database fermo");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(avanzamento.ultimoAvanzamento()).hasValue(ORA);
        assertThat(avanzamento.piuVecchioInElaborazione()).isEmpty();
    }

    @Test
    @DisplayName("Messaggi scartati: rallentata anche con la coda vuota")
    void scartati() {
        conteggi.set(Optional.of(new Conteggi(0, 1)));

        assertThat(stato(true).attuale()).isEqualTo(Stato.DEGRADATO);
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
        return new StatoRendicontazione(impostazioni, fabbrica.getBeanProvider(ServizioRendicontazione.class),
                fabbrica.getBeanProvider(CodaEventi.class), avanzamento, orologio);
    }
}
