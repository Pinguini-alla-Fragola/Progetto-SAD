package it.unina.picus.agenti.interno.applicazione;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Elimina ogni giorno, a lotti, le azioni preparate da più di {@link #CONSERVAZIONE}: servono all'utente e
 * all'assistente per vedere come è andata, non come registro. Il registro delle operazioni conserva le conferme.
 * Più istanze possono eseguirla insieme: eliminare due volte la stessa azione non ha effetti.
 */
@Component
class PuliziaAzioni {

    /** Per quanto tempo un'azione resta consultabile dopo la preparazione. */
    static final Duration CONSERVAZIONE = Duration.ofDays(30);
    static final int LOTTO = 1_000;
    private static final Logger LOG = LoggerFactory.getLogger(PuliziaAzioni.class);

    private final ArchivioAzioni archivio;
    private final Clock clock;

    PuliziaAzioni(ArchivioAzioni archivio, Clock clock) {
        this.archivio = archivio;
        this.clock = clock;
    }

    /** La prima volta qualche minuto dopo l'avvio, poi una volta al giorno. */
    @Scheduled(fixedDelayString = "${picus.agenti.azioni.pulizia:P1D}",
            initialDelayString = "${picus.agenti.azioni.pulizia-attesa:PT15M}")
    void eliminaAzioniVecchie() {
        Instant limite = clock.instant().minus(CONSERVAZIONE);
        long eliminate = 0;
        int lotto;
        do {
            lotto = archivio.eliminaPrimaDi(limite, LOTTO);
            eliminate += lotto;
        } while (lotto == LOTTO);
        if (eliminate > 0) {
            LOG.info("Assistenti AI: {} azioni preparate prima di {} eliminate", eliminate, limite);
        }
    }
}
