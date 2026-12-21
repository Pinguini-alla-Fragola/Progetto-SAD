package it.unina.picus.utenze.interno.persistenza;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Elimina i link monouso di attivazione e di recupero scaduti da oltre 30 giorni, tranne l'ultimo di ogni account
 * ({@link TokenMonousoRepository#eliminaScadutiPrimaDi}). Fino ad allora chi apre un link vecchio legge che è scaduto o
 * già utilizzato; dopo, che non è valido.
 */
@Component
class PuliziaLinkMonouso {

    private static final Logger LOG = LoggerFactory.getLogger(PuliziaLinkMonouso.class);
    private static final Duration CONSERVAZIONE = Duration.ofDays(30);

    private final TokenAttivazioneRepository attivazione;
    private final TokenRecuperoPasswordRepository recupero;
    private final Clock clock;

    PuliziaLinkMonouso(TokenAttivazioneRepository attivazione, TokenRecuperoPasswordRepository recupero, Clock clock) {
        this.attivazione = attivazione;
        this.recupero = recupero;
        this.clock = clock;
    }

    /** La prima volta qualche minuto dopo l'avvio, poi una volta al giorno. */
    @Scheduled(fixedDelayString = "${picus.utenze.link.pulizia:P1D}", initialDelayString = "PT20M")
    @Transactional
    void elimina() {
        Instant limite = clock.instant().minus(CONSERVAZIONE);
        int eliminati = attivazione.eliminaScadutiPrimaDi(limite) + recupero.eliminaScadutiPrimaDi(limite);
        if (eliminati > 0) {
            LOG.info("Link monouso: {} link scaduti eliminati", eliminati);
        }
    }
}
