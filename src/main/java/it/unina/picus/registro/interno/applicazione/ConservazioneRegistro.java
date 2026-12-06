package it.unina.picus.registro.interno.applicazione;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import it.unina.picus.registro.interno.dominio.PeriodoDiConservazione;

/**
 * Elimina ogni giorno le voci più vecchie del periodo di conservazione ({@code picus.registro.conservazione-mesi}), a
 * lotti, così una lunga eliminazione non blocca la scrittura delle voci nuove. Più istanze possono eseguirla insieme:
 * eliminare due volte la stessa voce non ha effetti.
 */
@Component
class ConservazioneRegistro {

    static final int LOTTO = 5_000;
    private static final Logger LOG = LoggerFactory.getLogger(ConservazioneRegistro.class);

    private final ArchivioRegistro archivio;
    private final PeriodoDiConservazione periodo;
    private final Clock clock;

    ConservazioneRegistro(ArchivioRegistro archivio, PeriodoDiConservazione periodo, Clock clock) {
        this.archivio = archivio;
        this.periodo = periodo;
        this.clock = clock;
    }

    /** La prima volta qualche minuto dopo l'avvio, poi una volta al giorno. */
    @Scheduled(fixedDelayString = "${picus.registro.pulizia.intervallo:P1D}",
            initialDelayString = "${picus.registro.pulizia.attesa-iniziale:PT10M}")
    void eliminaVociScadute() {
        Instant limite = periodo.limite(clock.instant());
        long eliminate = 0;
        int lotto;
        do {
            lotto = archivio.eliminaPrimaDi(limite, LOTTO);
            eliminate += lotto;
        } while (lotto == LOTTO);
        if (eliminate > 0) {
            LOG.info("Registro delle operazioni: {} voci precedenti a {} eliminate", eliminate, limite);
        }
    }

    /** Periodo letto una volta all'avvio: un valore fuori dai limiti ferma l'applicazione. */
    @Configuration(proxyBeanMethods = false)
    static class ConfigurazioneConservazione {

        @Bean
        PeriodoDiConservazione periodoDiConservazione(@Value("${picus.registro.conservazione-mesi}") int mesi) {
            return new PeriodoDiConservazione(mesi);
        }
    }
}
