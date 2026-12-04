package it.unina.picus.richieste.api;

import java.util.UUID;

/**
 * Porta pubblica del modulo richieste per annullare automaticamente le pratiche assegnate
 * a un erogatore (OPT o Operatore) al momento della revoca dell'utenza (#67).
 */
public interface AnnullamentoRevocaErogatoreApi {

    /**
     * Annulla automaticamente le richieste {@link RichiesteApi.StatoRichiesta#IN_PROGRAMMAZIONE} o
     * {@link RichiesteApi.StatoRichiesta#CONFERMATA} assegnate all'erogatore revocato, registra la
     * revoca come motivo e avvisa i soggetti coinvolti (Banco, OPT titolare ed erogatore assegnato)
     * nella transazione corrente del chiamante.
     *
     * <p><strong>Prerequisiti:</strong> richiede una transazione attiva ({@code Propagation.MANDATORY}).
     * Il modulo richieste la invoca da sé quando Utenze pubblica
     * {@link it.unina.picus.utenze.api.UtenzaRevocata}, in una transazione nuova aperta dopo il commit
     * della revoca; invocato senza transazione solleva
     * {@link org.springframework.transaction.IllegalTransactionStateException}.</p>
     *
     * @param erogatoreId identificativo dell'account OPT o Operatore revocato
     * @return numero di richieste annullate
     */
    int annullaRichiestePerRevocaErogatore(UUID erogatoreId);
}
