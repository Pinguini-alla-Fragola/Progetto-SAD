package it.unina.picus.richieste.interno.applicazione;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.richieste.api.AnnullamentoRevocaErogatoreApi;
import it.unina.picus.utenze.api.UtenzaRevocata;

/**
 * Annulla le pratiche assegnate all'erogatore revocato (#67) senza perdere il lavoro se un tentativo
 * fallisce.
 *
 * <p>La revoca registra l'erogatore in {@link CodaAnnullamentiRevoca} nella sua stessa transazione.
 * Dopo il commit un primo tentativo annulla le pratiche in una transazione nuova; se fallisce, la riga
 * resta e {@link #riprendiDovuti()} la riprende con attese crescenti. L'annullamento tocca solo pratiche
 * ancora In programmazione o Confermate, quindi ripeterlo non cambia l'esito.</p>
 *
 * <p>Le pratiche non si annullano nella transazione della revoca: la revoca tiene il lock dell'account,
 * mentre la conferma blocca prima la pratica e poi l'account, e l'ordine si invertirebbe. Dopo il commit
 * l'account è già revocato, quindi un'assegnazione o una conferma concorrente non può più sceglierlo.</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class AnnullamentoSuRevocaUtenza {

    private static final Logger LOG = LoggerFactory.getLogger(AnnullamentoSuRevocaUtenza.class);
    private static final int REVOCHE_PER_CICLO = 50;

    private final AnnullamentoRevocaErogatoreApi annullamento;
    private final CodaAnnullamentiRevoca coda;
    private final TransactionTemplate nuovaTransazione;

    AnnullamentoSuRevocaUtenza(AnnullamentoRevocaErogatoreApi annullamento, CodaAnnullamentiRevoca coda,
            PlatformTransactionManager transazioni) {
        this.annullamento = annullamento;
        this.coda = coda;
        this.nuovaTransazione = new TransactionTemplate(transazioni);
        this.nuovaTransazione.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Registra l'annullamento da fare nella transazione della revoca: se la registrazione fallisce,
     * fallisce anche la revoca.
     *
     * @param evento revoca in corso
     */
    @EventListener
    void registraRevoca(UtenzaRevocata evento) {
        coda.accoda(evento.accountId());
    }

    /**
     * Primo tentativo, subito dopo il commit della revoca.
     *
     * @param evento revoca appena confermata
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void suRevoca(UtenzaRevocata evento) {
        elabora(evento.accountId());
    }

    /** Riprende gli annullamenti rimasti in coda dopo un fallimento o un riavvio. */
    @Scheduled(fixedDelayString = "${picus.richieste.ripresa-annullamenti-revoca:PT1M}",
            initialDelayString = "${picus.richieste.ripresa-annullamenti-revoca:PT1M}")
    void riprendiDovuti() {
        coda.dovuti(REVOCHE_PER_CICLO).forEach(this::elabora);
    }

    /**
     * Annulla le pratiche dell'erogatore e toglie la riga nella stessa transazione. Se fallisce, la
     * riga resta e il tentativo successivo è rimandato.
     *
     * @param erogatoreId account revocato
     * @return {@code true} se questo tentativo ha completato l'annullamento
     */
    boolean elabora(UUID erogatoreId) {
        try {
            return Boolean.TRUE.equals(nuovaTransazione.execute(stato -> {
                if (!coda.prenota(erogatoreId)) {
                    return false;
                }
                annullamento.annullaRichiestePerRevocaErogatore(erogatoreId);
                coda.completa(erogatoreId);
                return true;
            }));
        } catch (RuntimeException e) {
            LOG.error("Pratiche non annullate dopo la revoca dell'account {}: nuovo tentativo più tardi",
                    erogatoreId, e);
            rinvia(erogatoreId);
            return false;
        }
    }

    private void rinvia(UUID erogatoreId) {
        try {
            nuovaTransazione.executeWithoutResult(stato -> coda.rinvia(erogatoreId));
        } catch (RuntimeException e) {
            LOG.error("Nuovo tentativo non registrato per l'account {}: resta dovuto", erogatoreId, e);
        }
    }
}
