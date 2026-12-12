package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.utenze.interno.applicazione.Geocodificatore.Coordinate;
import it.unina.picus.utenze.interno.applicazione.SceltaIndirizzi.SedeScelta;

@Tag("unit")
@DisplayName("Scelta firmata di un indirizzo suggerito")
class SceltaIndirizziTest {

    private static final Instant ORA = Instant.parse("2026-12-08T10:00:00Z");
    private static final UUID OPT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Coordinate PUNTO = new Coordinate(40.841298, 14.248778);

    private final OrologioRegolabile orologio = new OrologioRegolabile(ORA);
    private final SceltaIndirizzi scelte = new SceltaIndirizzi(orologio);

    @Test
    @DisplayName("La scelta firmata riporta indirizzo e coordinate all'OPT e al comune a cui è stata suggerita")
    void verificaLaPropria() {
        String scelta = scelte.firma(OPT, "063049", "Via Toledo 156", PUNTO);

        assertThat(scelte.verifica(scelta, OPT, "063049")).contains(new SedeScelta("Via Toledo 156", PUNTO));
    }

    @Test
    @DisplayName("Non vale per un'altra OPT né per un altro comune")
    void vincoli() {
        String scelta = scelte.firma(OPT, "063049", "Via Toledo 156", PUNTO);

        assertThat(scelte.verifica(scelta, UUID.randomUUID(), "063049")).as("altra OPT").isEmpty();
        assertThat(scelte.verifica(scelta, OPT, "061005")).as("altro comune").isEmpty();
    }

    @Test
    @DisplayName("Vale fino a 30 minuti compresi, non un secondo dopo")
    void scadenza() {
        String scelta = scelte.firma(OPT, "063049", "Via Toledo 156", PUNTO);

        orologio.ora = ORA.plus(SceltaIndirizzi.DURATA);
        assertThat(scelte.verifica(scelta, OPT, "063049")).as("allo scadere").isPresent();
        orologio.ora = ORA.plus(SceltaIndirizzi.DURATA).plusSeconds(1);
        assertThat(scelte.verifica(scelta, OPT, "063049")).as("dopo la scadenza").isEmpty();
    }

    @Test
    @DisplayName("Un contenuto cambiato, o firmato con la chiave di un'altra istanza, non vale")
    void alterata() {
        String scelta = scelte.firma(OPT, "063049", "Via Toledo 156", PUNTO);
        String firma = scelta.substring(scelta.indexOf('.'));
        String contenuto = new String(Base64.getUrlDecoder().decode(scelta.substring(0, scelta.indexOf('.'))),
                StandardCharsets.UTF_8);
        String altro = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(contenuto.replace("Via Toledo 156", "Via Toledo 1").getBytes(StandardCharsets.UTF_8));

        assertThat(scelte.verifica(altro + firma, OPT, "063049")).as("contenuto cambiato").isEmpty();
        assertThat(new SceltaIndirizzi(orologio).verifica(scelta, OPT, "063049")).as("chiave di un'altra istanza")
                .isEmpty();
    }

    @ParameterizedTest(name = "\"{0}\" non è una scelta")
    @NullSource
    @ValueSource(strings = {"", ".", "abc", "a.b.c", "%%%.%%%", "Via Toledo 156"})
    void malformata(String scelta) {
        assertThat(scelte.verifica(scelta, OPT, "063049")).isEmpty();
    }

    @Test
    @DisplayName("Una scelta oltre la lunghezza massima non è letta")
    void troppoLunga() {
        assertThat(scelte.verifica("a".repeat(SceltaIndirizzi.LUNGHEZZA_MASSIMA + 1), OPT, "063049")).isEmpty();
    }

    private static final class OrologioRegolabile extends Clock {
        private Instant ora;

        OrologioRegolabile(Instant ora) {
            this.ora = ora;
        }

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
            return ora;
        }
    }
}
