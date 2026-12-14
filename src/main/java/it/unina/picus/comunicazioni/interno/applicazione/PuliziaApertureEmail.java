package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import it.unina.picus.comunicazioni.interno.dominio.ArchivioAperture;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAperture;

/**
 * Chiude e conserva entro i tempi le campagne della misurazione delle aperture (#262): ogni minuto, se non diversamente
 * configurato con {@code picus.comunicazioni.aperture-email.pulizia}, cancella il codice delle campagne la cui finestra
 * di 168 ore è finita, elimina quelle rimaste senza invii riusciti e i totali dei mesi chiusi da più di 12 mesi. Più
 * istanze possono eseguirla insieme: ripetere le stesse operazioni non ha effetti.
 */
@Component
class PuliziaApertureEmail {

    private static final Logger LOG = LoggerFactory.getLogger(PuliziaApertureEmail.class);

    private final ArchivioAperture archivio;
    private final Clock clock;

    PuliziaApertureEmail(ArchivioAperture archivio, Clock clock) {
        this.archivio = archivio;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${picus.comunicazioni.aperture-email.pulizia}",
            initialDelayString = "${picus.comunicazioni.aperture-email.pulizia}")
    void pulisci() {
        Instant ora = clock.instant();
        int chiuse = archivio.chiudiCampagneScadute(ora, ora.minus(RegoleAperture.FINESTRA));
        int eliminate = archivio.eliminaCampagnePrima(RegoleAperture.primoMeseConservato(ora));
        if (chiuse + eliminate > 0) {
            LOG.debug("Misurazione delle aperture: {} campagne chiuse o senza invii, {} oltre la conservazione",
                    chiuse, eliminate);
        }
    }
}
