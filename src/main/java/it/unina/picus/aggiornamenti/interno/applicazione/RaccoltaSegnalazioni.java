package it.unina.picus.aggiornamenti.interno.applicazione;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;

/**
 * Raccoglie i segnali di ogni transazione e li consegna dopo il commit; con il rollback si perdono. Nessuna tabella:
 * un segnale perso per un riavvio si recupera con la rilettura che il browser fa a ogni riconnessione.
 */
@Service
class RaccoltaSegnalazioni implements SegnalazioniApi {

    private static final Logger LOG = LoggerFactory.getLogger(RaccoltaSegnalazioni.class);

    private final RegistroConnessioni registro;

    RaccoltaSegnalazioni(RegistroConnessioni registro) {
        this.registro = registro;
    }

    @Override
    public void segnala(Argomento argomento, UUID risorsaId, Destinatari destinatari) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Segnale fuori da una transazione: usa segnalaSalvato");
        }
        raccoltaDellaTransazione().aggiungi(new Segnalazione(argomento, risorsaId, destinatari));
    }

    @Override
    public void segnalaSalvato(Argomento argomento, UUID risorsaId, Destinatari destinatari) {
        registro.consegna(List.of(new Segnalazione(argomento, risorsaId, destinatari)));
    }

    /**
     * La raccolta della transazione corrente. Una transazione interna con {@code REQUIRES_NEW} sospende le
     * sincronizzazioni di quella esterna, quindi ha la sua raccolta e consegna al proprio commit.
     */
    private Raccolta raccoltaDellaTransazione() {
        for (TransactionSynchronization sincronizzazione : TransactionSynchronizationManager.getSynchronizations()) {
            if (sincronizzazione instanceof Raccolta raccolta) {
                return raccolta;
            }
        }
        Raccolta nuova = new Raccolta(registro);
        TransactionSynchronizationManager.registerSynchronization(nuova);
        return nuova;
    }

    /** Segnali di una transazione: i doppioni si fondono. */
    private static final class Raccolta implements TransactionSynchronization {

        private final RegistroConnessioni registro;
        private final Set<Segnalazione> segnalazioni = new LinkedHashSet<>();

        private Raccolta(RegistroConnessioni registro) {
            this.registro = registro;
        }

        private void aggiungi(Segnalazione segnalazione) {
            segnalazioni.add(segnalazione);
        }

        /** Il comando è già confermato: un errore dei segnali si annota, senza farlo apparire fallito. */
        @Override
        public void afterCommit() {
            try {
                registro.consegna(segnalazioni);
            } catch (RuntimeException errore) {
                LOG.warn("Segnali dopo il commit non consegnati: i browser si riallineano alla riconnessione", errore);
            }
        }
    }
}
