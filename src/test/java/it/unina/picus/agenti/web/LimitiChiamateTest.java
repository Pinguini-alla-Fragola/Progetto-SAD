package it.unina.picus.agenti.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@DisplayName("Assistenti AI: limiti delle chiamate per account")
@Tag("unit")
@Tag("task-603")
class LimitiChiamateTest {

    private final OrologioMobile orologio = new OrologioMobile(Instant.parse("2026-12-13T09:00:00Z"));
    private final LimitiChiamate<UUID> limiti = new LimitiChiamate<>(orologio);
    private final UUID account = UUID.randomUUID();

    @Test
    @DisplayName("Sessanta chiamate al minuto; la sessantunesima aspetta la fine della finestra")
    void perMinuto() {
        for (int i = 0; i < LimitiChiamate.PER_MINUTO; i++) {
            limiti.prenota(account).orElseThrow().rilascia();
        }
        orologio.avanza(Duration.ofSeconds(20));

        assertThat(limiti.prenota(account)).isEmpty();
        assertThat(limiti.attesaSecondi(account)).isBetween(40L, 41L);
        assertThat(limiti.prenota(UUID.randomUUID())).as("gli altri account non aspettano").isPresent();

        orologio.avanza(Duration.ofSeconds(40));
        assertThat(limiti.prenota(account)).isPresent();
    }

    @Test
    @DisplayName("Quattro chiamate insieme; una che finisce libera il posto")
    void inParallelo() {
        List<LimitiChiamate.Permesso> inCorso = new ArrayList<>();
        for (int i = 0; i < LimitiChiamate.IN_PARALLELO; i++) {
            inCorso.add(limiti.prenota(account).orElseThrow());
        }

        assertThat(limiti.prenota(account)).isEmpty();

        inCorso.removeFirst().rilascia();
        Optional<LimitiChiamate.Permesso> libero = limiti.prenota(account);
        assertThat(libero).isPresent();
    }

    @Test
    @DisplayName("Una chiamata respinta per il limite al minuto non occupa un posto in parallelo")
    void respintaNonOccupa() {
        for (int i = 0; i < LimitiChiamate.PER_MINUTO; i++) {
            limiti.prenota(account).orElseThrow().rilascia();
        }
        for (int i = 0; i < 10; i++) {
            assertThat(limiti.prenota(account)).isEmpty();
        }
        orologio.avanza(Duration.ofMinutes(1));

        for (int i = 0; i < LimitiChiamate.IN_PARALLELO; i++) {
            assertThat(limiti.prenota(account)).isPresent();
        }
        assertThat(limiti.attesaSecondi(UUID.randomUUID())).isEqualTo(1);
    }

    @Test
    @DisplayName("Oltre le chiamate in corso in tutto PICUS anche un account nuovo aspetta; il rifiuto non consuma il "
            + "minuto")
    void inTotale() {
        LimitiChiamate<UUID> piccoli = new LimitiChiamate<>(orologio, LimitiChiamate.PER_MINUTO, 3);
        List<LimitiChiamate.Permesso> inCorso = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            inCorso.add(piccoli.prenota(UUID.randomUUID()).orElseThrow());
        }

        assertThat(piccoli.prenota(account)).isEmpty();
        assertThat(piccoli.attesaSecondi(account)).as("Retry-After breve: il posto si libera presto").isEqualTo(1);

        inCorso.removeFirst().rilascia();
        assertThat(piccoli.prenota(account)).isPresent();
        assertThat(LimitiChiamate.IN_TOTALE).isGreaterThan(LimitiChiamate.IN_PARALLELO);
    }

    private static final class OrologioMobile extends Clock {
        private Instant adesso;

        OrologioMobile(Instant inizio) {
            this.adesso = inizio;
        }

        void avanza(Duration durata) {
            adesso = adesso.plus(durata);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }

        @Override
        public Instant instant() {
            return adesso;
        }
    }
}
