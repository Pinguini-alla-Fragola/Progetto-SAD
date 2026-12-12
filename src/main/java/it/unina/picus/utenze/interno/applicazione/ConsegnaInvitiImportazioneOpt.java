package it.unina.picus.utenze.interno.applicazione;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import it.unina.picus.shared.LavoroSvegliabile;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;

import jakarta.annotation.PreDestroy;

/**
 * Consegna gli inviti persistiti dopo il commit e fuori dalla richiesta HTTP: un giro parte su un thread suo al commit
 * di chi accoda ({@link InvitoOptAccodato}). Il controllo periodico,
 * {@code picus.utenze.importazione.intervallo-consegna-inviti}, serve ai nuovi tentativi e a quanto accodato prima di
 * un riavvio.
 */
@Component
class ConsegnaInvitiImportazioneOpt {

    private static final Logger LOG = LoggerFactory.getLogger(ConsegnaInvitiImportazioneOpt.class);
    static final int INVITI_PER_CICLO = 50;

    private final CodaInvitiImportazioneOpt coda;
    private final ConsegnaLinkAttivazione consegnaLink;
    private final LavoroSvegliabile giri = new LavoroSvegliabile("inviti-opt", this::consegnaInAttesa);

    ConsegnaInvitiImportazioneOpt(CodaInvitiImportazioneOpt coda, ConsegnaLinkAttivazione consegnaLink) {
        this.coda = coda;
        this.consegnaLink = consegnaLink;
    }

    /**
     * Fa partire un giro dopo il commit della transazione che ha accodato l'invito.
     *
     * @param accodato invito appena confermato
     */
    @TransactionalEventListener(fallbackExecution = true)
    void dopoLAccodamento(InvitoOptAccodato accodato) {
        giri.sveglia();
    }

    @Scheduled(fixedDelayString = "${picus.utenze.importazione.intervallo-consegna-inviti:PT60S}",
            initialDelayString = "${picus.utenze.importazione.intervallo-consegna-inviti:PT60S}")
    void controlloPeriodico() {
        giri.sveglia();
    }

    @PreDestroy
    void chiudi() {
        giri.chiudi();
    }

    /**
     * Consegna gli inviti disponibili, fino a {@value #INVITI_PER_CICLO}.
     *
     * @return vero se si è fermato al limite e la coda può avere altri inviti
     */
    boolean consegnaInAttesa() {
        for (int i = 0; i < INVITI_PER_CICLO; i++) {
            var prenotazione = coda.prenota();
            if (prenotazione.isEmpty()) {
                return false;
            }
            var invito = prenotazione.orElseThrow();
            if (consegnaLink.consegna(invito.dati()) == Esito.NON_RIUSCITO) {
                if (invito.tentativo() == CodaInvitiImportazioneOpt.MASSIMO_TENTATIVI) {
                    LOG.warn("Tentativi automatici esauriti per l'invito OPT (accountId={})", invito.accountId());
                } else {
                    LOG.warn("Consegna dell'invito OPT da riprovare (accountId={}, tentativo={})",
                            invito.accountId(), invito.tentativo());
                }
                continue;
            }
            coda.completa(invito);
        }
        return true;
    }
}
