package it.unina.picus.rendicontazione.compilatori;

import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;

import it.unina.picus.rendicontazione.compilatori.FotografiaAccount.RuoloCompilatore;
import it.unina.picus.rendicontazione.compilatori.FotografiaAccount.StatoAccount;
import it.unina.picus.rendicontazione.utenze.ClientUtenze;
import it.unina.picus.rendicontazione.utenze.ClientUtenze.CompilatoreJson;
import it.unina.picus.rendicontazione.utenze.ClientUtenze.PaginaCompilatoriJson;

/**
 * Carica la replica dei compilatori da Utenze finché la fotografia iniziale non è applicata tutta: al primo avvio e,
 * se Utenze non risponde, a ogni minuto finché non riesce. Gli eventi arrivati nel frattempo restano validi: ogni account tiene la sequenza più alta fra
 * quella della fotografia e quella degli eventi.
 */
@Component
class FotografiaIniziale {

    private static final Logger LOG = LoggerFactory.getLogger(FotografiaIniziale.class);
    private static final int DIMENSIONE = 500;

    private final ClientUtenze utenze;
    private final ReplicaCompilatori replica;
    private final TransactionTemplate transazione;
    private final AtomicBoolean completata = new AtomicBoolean();

    FotografiaIniziale(ClientUtenze utenze, ReplicaCompilatori replica, PlatformTransactionManager transazioni) {
        this.utenze = utenze;
        this.replica = replica;
        this.transazione = new TransactionTemplate(transazioni);
    }

    @EventListener(ApplicationReadyEvent.class)
    void allAvvio() {
        carica();
    }

    @Scheduled(fixedDelayString = "${rendicontazione.completezza.intervallo:60s}",
            initialDelayString = "${rendicontazione.completezza.intervallo:60s}")
    void riprova() {
        carica();
    }

    /**
     * Legge tutte le pagine e le applica, ognuna nella propria transazione.
     *
     * @return se la replica è pronta
     */
    boolean carica() {
        if (completata.get()) {
            return true;
        }
        if (Boolean.TRUE.equals(transazione.execute(stato -> replica.fotografiaCaricata()))) {
            completata.set(true);
            return true;
        }
        try {
            int pagina = 0;
            int totale;
            Long sequenza = null;
            do {
                // Dalla seconda pagina si chiede la fotografia alla sequenza della prima: tutte le pagine sono coerenti.
                PaginaCompilatoriJson letta = utenze.compilatori(pagina, DIMENSIONE, sequenza);
                transazione.executeWithoutResult(stato -> letta.compilatori().forEach(this::applica));
                totale = letta.totalePagine();
                sequenza = letta.sequenza();
                pagina++;
            } while (pagina < totale);
            long riferimento = sequenza;
            transazione.executeWithoutResult(stato -> replica.fotografiaApplicata(riferimento));
            completata.set(true);
            LOG.info("Replica dei compilatori caricata da Utenze ({} pagine)", pagina);
            return true;
        } catch (RestClientException ex) {
            LOG.warn("Replica dei compilatori non caricata, si riprova fra un minuto: {}", ex.getMessage());
            return false;
        }
    }

    private void applica(CompilatoreJson account) {
        replica.applica(new FotografiaAccount(account.accountId(), RuoloCompilatore.valueOf(account.ruolo()),
                StatoAccount.valueOf(account.stato()), account.nome(), account.riferimento(), account.sequenza()));
    }
}
