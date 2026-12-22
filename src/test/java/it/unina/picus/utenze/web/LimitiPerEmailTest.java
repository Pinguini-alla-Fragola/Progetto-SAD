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
@DisplayName("Limiti per email: 3 ogni 5 minuti e 10 nelle 24 ore da ogni origine, 100 nelle 24 ore in tutto")
class LimitiPerEmailTest {

    private static final String EMAIL = "vittima@picus.test";
    private static final String ORIGINE = "192.0.2.1";

    private final OrologioMobile orologio = new OrologioMobile(Instant.parse("2026-12-10T08:00:00Z"));
    private final ConfigurazioneLimitatori configurazione = new ConfigurazioneLimitatori();
    private final LimitiPerEmail limiti = new LimitiPerEmail(configurazione.limitatoreRecuperoPassword(orologio),
            configurazione.limitatoreEmailSenzaSessioneGiornaliere(orologio, 10),
            configurazione.limitatoreEmailSenzaSessioneTotale(orologio, 100));

    @Test
    @DisplayName("L'undicesima richiesta nelle 24 ore è rifiutata anche se il limite breve la ammetterebbe")
    void undicesimaNelGiorno() {
        for (int i = 0; i < 10; i++) {
            assertThat(limiti.ammetti(EMAIL, ORIGINE)).as("richiesta %d", i + 1).isPresent();
            orologio.avanza(Duration.ofMinutes(10));
        }

        assertThat(limiti.ammetti(EMAIL, ORIGINE)).isEmpty();
        assertThat(limiti.ammetti("altra@picus.test", ORIGINE)).isPresent();

        orologio.avanza(Duration.ofHours(23));
        assertThat(limiti.ammetti(EMAIL, ORIGINE)).as("le prime richieste sono uscite dalle 24 ore").isPresent();
    }

    @Test
    @DisplayName("Il limite breve resta: la quarta richiesta in 5 minuti è rifiutata e non consuma il giorno")
    void limiteBreve() {
        for (int i = 0; i < 3; i++) {
            assertThat(limiti.ammetti(EMAIL, ORIGINE)).isPresent();
        }
        assertThat(limiti.ammetti(EMAIL, ORIGINE)).isEmpty();

        for (int giro = 0; giro < 2; giro++) {
            orologio.avanza(Duration.ofMinutes(6));
            for (int i = 0; i < 3; i++) {
                assertThat(limiti.ammetti(EMAIL, ORIGINE)).isPresent();
            }
        }
        orologio.avanza(Duration.ofMinutes(6));
        assertThat(limiti.ammetti(EMAIL, ORIGINE)).as("nove richieste ammesse, la decima ancora sì").isPresent();
        orologio.avanza(Duration.ofMinutes(6));
        assertThat(limiti.ammetti(EMAIL, ORIGINE)).as("undicesima del giorno").isEmpty();
    }

    @Test
    @DisplayName("Una richiesta non presa in carico restituisce il posto in tutti i limiti")
    void rilascio() {
        Optional<LimitiPerEmail.Ammissioni> prima = limiti.ammetti(EMAIL, ORIGINE);
        assertThat(prima).isPresent();
        limiti.rilascia(prima.get());

        for (int i = 0; i < 3; i++) {
            assertThat(limiti.ammetti(EMAIL, ORIGINE)).isPresent();
        }
    }

    @Test
    @DisplayName("Chi esaurisce il proprio limite non blocca lo stesso indirizzo da un'altra origine")
    void origineSeparata() {
        esaurisci("198.51.100.1");
        assertThat(limiti.ammetti(EMAIL, "198.51.100.1")).as("origine esaurita").isEmpty();

        assertThat(limiti.ammetti(EMAIL, ORIGINE)).as("il titolare, da un'altra origine").isPresent();
    }

    @Test
    @DisplayName("Oltre il totale delle 24 ore l'email è ferma da ogni origine e i rifiuti non consumano gli altri limiti")
    void totaleDaTutteLeOrigini() {
        for (int i = 1; i <= 10; i++) {
            esaurisci("198.51.100." + i);
        }

        for (int i = 0; i < 20; i++) {
            assertThat(limiti.ammetti(EMAIL, ORIGINE)).as("centunesima email del giorno").isEmpty();
        }
        assertThat(limiti.ammetti("altra@picus.test", ORIGINE)).as("un'altra email").isPresent();

        orologio.avanza(Duration.ofHours(20).plusMinutes(41));
        assertThat(limiti.ammetti(EMAIL, ORIGINE)).as("la prima richiesta è uscita dalle 24 ore").isPresent();
    }

    @Test
    @DisplayName("Una richiesta non presa in carico restituisce il posto anche nel totale")
    void rilascioDelTotale() {
        for (int i = 1; i <= 9; i++) {
            esaurisci("198.51.100." + i);
        }
        for (int i = 0; i < 9; i++) {
            assertThat(limiti.ammetti(EMAIL, "198.51.100.10")).isPresent();
            orologio.avanza(Duration.ofMinutes(2));
        }

        limiti.rilascia(limiti.ammetti(EMAIL, ORIGINE).orElseThrow());

        assertThat(limiti.ammetti(EMAIL, ORIGINE)).as("ultimo posto del giorno").isPresent();
        assertThat(limiti.ammetti(EMAIL, ORIGINE)).isEmpty();
    }

    /** Dieci richieste ammesse dalla stessa origine, a due minuti l'una dall'altra. */
    private void esaurisci(String origine) {
        for (int i = 0; i < 10; i++) {
            assertThat(limiti.ammetti(EMAIL, origine)).as("%s, richiesta %d", origine, i + 1).isPresent();
            orologio.avanza(Duration.ofMinutes(2));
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
