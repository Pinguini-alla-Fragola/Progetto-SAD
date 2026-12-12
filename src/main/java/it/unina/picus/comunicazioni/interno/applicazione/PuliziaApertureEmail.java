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
 * Elimina i dati della misurazione delle aperture che non servono più (#262): ogni minuto, se non diversamente
 * configurato con {@code picus.comunicazioni.aperture-email.pulizia}, gli invii la cui finestra di 168 ore è finita,
 * con i codici e il legame all'account, e quelli mai riusciti preparati da più di 168 ore; le chiavi degli account dei
 * mesi chiusi; i conteggi dei mesi chiusi da più di 12 mesi. Più istanze possono eseguirla insieme: eliminare due volte
 * gli stessi dati non ha effetti.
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
        int invii = archivio.eliminaInviiScaduti(ora, ora.minus(RegoleAperture.FINESTRA));
        int chiavi = archivio.eliminaChiaviPrima(RegoleAperture.meseDi(ora));
        int gruppi = archivio.eliminaConteggiPrima(RegoleAperture.primoMeseConservato(ora));
        if (invii + chiavi + gruppi > 0) {
            LOG.debug("Misurazione delle aperture: eliminati {} invii scaduti, {} chiavi di mesi chiusi, {} gruppi "
                    + "oltre la conservazione", invii, chiavi, gruppi);
        }
    }
}
