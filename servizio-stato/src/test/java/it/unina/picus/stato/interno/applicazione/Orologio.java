package it.unina.picus.stato.interno.applicazione;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** Orologio delle prove: fermo finché la prova non lo sposta. */
final class Orologio extends Clock {
    private Instant adesso;

    Orologio(Instant adesso) {
        this.adesso = adesso;
    }

    void avanza(Duration durata) {
        adesso = adesso.plus(durata);
    }

    @Override
    public Instant instant() {
        return adesso;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zona) {
        return this;
    }
}
