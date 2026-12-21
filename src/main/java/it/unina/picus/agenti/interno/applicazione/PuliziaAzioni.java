package it.unina.picus.agenti.interno.applicazione;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.IntSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Elimina ogni giorno, a lotti, le azioni preparate da più di {@link #CONSERVAZIONE}: servono all'utente e
 * all'assistente per vedere come è andata, non come registro. Il registro delle operazioni conserva le conferme.
 * Elimina poi i collegamenti chiusi o scaduti e i tentativi decisi dal Banco dallo stesso tempo: legano un account
 * agli assistenti che ha usato e non servono più. Un collegamento porta con sé le sue azioni, che a quel punto sono
 * più vecchie della sua chiusura. Più istanze possono eseguirla insieme: eliminare due volte non ha effetti.
 */
@Component
class PuliziaAzioni {

    /** Per quanto tempo restano un'azione dopo la preparazione e un collegamento o un tentativo dopo la chiusura. */
    static final Duration CONSERVAZIONE = Duration.ofDays(30);
    static final int LOTTO = 1_000;
    private static final Logger LOG = LoggerFactory.getLogger(PuliziaAzioni.class);

    private final ArchivioAzioni archivio;
    private final ArchivioAssistenti assistenti;
    private final Clock clock;

    PuliziaAzioni(ArchivioAzioni archivio, ArchivioAssistenti assistenti, Clock clock) {
        this.archivio = archivio;
        this.assistenti = assistenti;
        this.clock = clock;
    }

    /** La prima volta qualche minuto dopo l'avvio, poi una volta al giorno. */
    @Scheduled(fixedDelayString = "${picus.agenti.azioni.pulizia:P1D}",
            initialDelayString = "${picus.agenti.azioni.pulizia-attesa:PT15M}")
    void elimina() {
        Instant limite = clock.instant().minus(CONSERVAZIONE);
        long azioni = aLotti(() -> archivio.eliminaPrimaDi(limite, LOTTO));
        long collegamenti = aLotti(() -> assistenti.eliminaCollegamentiChiusiPrimaDi(limite, LOTTO));
        long tentativi = aLotti(() -> assistenti.eliminaTentativiDecisiPrimaDi(limite, LOTTO));
        if (azioni + collegamenti + tentativi > 0) {
            LOG.info("Assistenti AI: eliminati {} azioni, {} collegamenti chiusi e {} tentativi decisi prima di {}",
                    azioni, collegamenti, tentativi, limite);
        }
    }

    private static long aLotti(IntSupplier eliminazione) {
        long eliminati = 0;
        int lotto;
        do {
            lotto = eliminazione.getAsInt();
            eliminati += lotto;
        } while (lotto == LOTTO);
        return eliminati;
    }
}
