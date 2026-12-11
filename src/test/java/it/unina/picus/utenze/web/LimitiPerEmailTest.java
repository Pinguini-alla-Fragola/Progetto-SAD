package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Limite breve e limite giornaliero sulla stessa email digitata (SEC-110). */
@Tag("unit")
@DisplayName("Limiti per email: 3 ogni 5 minuti e 10 nelle 24 ore")
class LimitiPerEmailTest {

    private static final String EMAIL = "vittima@picus.test";

    private final OrologioMobile orologio = new OrologioMobile(Instant.parse("2026-12-10T08:00:00Z"));
    private final ConfigurazioneLimitatori configurazione = new ConfigurazioneLimitatori();
    private final LimitiPerEmail limiti = new LimitiPerEmail(configurazione.limitatoreRecuperoPassword(orologio),
            configurazione.limitatoreEmailSenzaSessioneGiornaliere(orologio, 10));

    @Test
    @DisplayName("L'undicesima richiesta nelle 24 ore è rifiutata anche se il limite breve la ammetterebbe")
    void undicesimaNelGiorno() {
        for (int i = 0; i < 10; i++) {
            assertThat(limiti.ammetti(EMAIL)).as("richiesta %d", i + 1).isPresent();
            orologio.avanza(Duration.ofMinutes(10));
        }

        assertThat(limiti.ammetti(EMAIL)).isEmpty();
        assertThat(limiti.ammetti("altra@picus.test")).isPresent();

        orologio.avanza(Duration.ofHours(23));
        assertThat(limiti.ammetti(EMAIL)).as("le prime richieste sono uscite dalle 24 ore").isPresent();
    }

    @Test
    @DisplayName("Il limite breve resta: la quarta richiesta in 5 minuti è rifiutata e non consuma il giorno")
    void limiteBreve() {
        for (int i = 0; i < 3; i++) {
            assertThat(limiti.ammetti(EMAIL)).isPresent();
        }
        assertThat(limiti.ammetti(EMAIL)).isEmpty();

        for (int giro = 0; giro < 2; giro++) {
            orologio.avanza(Duration.ofMinutes(6));
            for (int i = 0; i < 3; i++) {
                assertThat(limiti.ammetti(EMAIL)).isPresent();
            }
        }
        orologio.avanza(Duration.ofMinutes(6));
        assertThat(limiti.ammetti(EMAIL)).as("nove richieste ammesse, la decima ancora sì").isPresent();
        orologio.avanza(Duration.ofMinutes(6));
        assertThat(limiti.ammetti(EMAIL)).as("undicesima del giorno").isEmpty();
    }

    @Test
    @DisplayName("Una richiesta non presa in carico restituisce il posto in entrambi i limiti")
    void rilascio() {
        Optional<LimitiPerEmail.Ammissioni> prima = limiti.ammetti(EMAIL);
        assertThat(prima).isPresent();
        limiti.rilascia(prima.get());

        for (int i = 0; i < 3; i++) {
            assertThat(limiti.ammetti(EMAIL)).isPresent();
        }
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
