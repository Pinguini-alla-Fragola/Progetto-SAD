package it.unina.picus.richieste.interno.applicazione;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.richieste.api.AnnullamentoRevocaErogatoreApi;
import it.unina.picus.utenze.api.UtenzaRevocata;

/**
 * Annulla le pratiche assegnate all'erogatore revocato (#67) dopo il commit della revoca.
 *
 * <p>La revoca tiene il lock dell'account mentre la conferma blocca prima la pratica e poi l'account:
 * annullare nella stessa transazione invertirebbe quell'ordine. Dopo il commit l'account è già
 * revocato, quindi un'assegnazione o una conferma concorrente non può più sceglierlo.</p>
 */
@Component
class AnnullamentoSuRevocaUtenza {

    private static final Logger LOG = LoggerFactory.getLogger(AnnullamentoSuRevocaUtenza.class);

    private final AnnullamentoRevocaErogatoreApi annullamento;
    private final TransactionTemplate nuovaTransazione;

    AnnullamentoSuRevocaUtenza(AnnullamentoRevocaErogatoreApi annullamento, PlatformTransactionManager transazioni) {
        this.annullamento = annullamento;
        this.nuovaTransazione = new TransactionTemplate(transazioni);
        this.nuovaTransazione.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Annulla in una transazione nuova le pratiche assegnate all'account revocato. Un errore resta nel
     * log: la revoca è già confermata e la conferma di un accordo ricontrolla comunque l'erogatore.
     *
     * @param evento revoca appena confermata
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void suRevoca(UtenzaRevocata evento) {
        try {
            nuovaTransazione.executeWithoutResult(
                    stato -> annullamento.annullaRichiestePerRevocaErogatore(evento.accountId()));
        } catch (RuntimeException e) {
            LOG.error("Pratiche non annullate dopo la revoca dell'account {}", evento.accountId(), e);
        }
    }
}
