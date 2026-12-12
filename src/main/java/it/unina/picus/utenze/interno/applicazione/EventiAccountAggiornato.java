package it.unina.picus.utenze.interno.applicazione;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import it.unina.picus.shared.eventi.OutboxEventi;

/**
 * Evento {@code AccountAggiornato} verso i servizi esterni (event-carried state transfer): una fotografia completa di
 * ogni account OPT od operatore cambiato in una transazione, scritta nell'outbox appena prima del commit.
 *
 * <p>Durante la transazione la persistenza {@linkplain #segna(UUID) segna} gli account di cui cambia stato, nome o
 * riferimento; subito prima del commit, quando tutte le modifiche sono già scritte, {@link #pubblicaSegnati()}
 * rilegge le fotografie e scrive una riga di outbox per account. Se la transazione si annulla, nessun evento.</p>
 */
@Component
public class EventiAccountAggiornato {

    private final FotografieCompilatori fotografie;
    private final OutboxEventi outbox;

    EventiAccountAggiornato(FotografieCompilatori fotografie, OutboxEventi outbox) {
        this.fotografie = fotografie;
        this.outbox = outbox;
    }

    /**
     * Segna un account cambiato nella transazione corrente. Fuori da una transazione non fa nulla.
     *
     * @param accountId account cambiato
     */
    public void segna(UUID accountId) {
        if (accountId == null || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        segnati(true).add(accountId);
    }

    /**
     * Scrive nell'outbox la fotografia degli account segnati nella transazione corrente, una volta sola per account.
     * Da chiamare appena prima del commit, dopo l'ultima scrittura delle modifiche.
     */
    public void pubblicaSegnati() {
        Set<UUID> segnati = segnati(false);
        if (segnati == null || segnati.isEmpty()) {
            return;
        }
        Set<UUID> daPubblicare = Set.copyOf(segnati);
        segnati.clear();
        for (FotografiaCompilatore fotografia : fotografie.senzaSequenza(daPubblicare)) {
            outbox.scrivi(FotografieCompilatori.ACCOUNT_AGGIORNATO, fotografia.accountId().toString(),
                    fotografia::conSequenza);
        }
    }

    /** Gli account segnati vivono con la transazione: un REQUIRES_NEW ne ha di propri. */
    @SuppressWarnings("unchecked")
    private Set<UUID> segnati(boolean crea) {
        Object attuale = TransactionSynchronizationManager.getResource(this);
        if (attuale != null || !crea) {
            return (Set<UUID>) attuale;
        }
        Set<UUID> nuovi = new LinkedHashSet<>();
        TransactionSynchronizationManager.bindResource(this, nuovi);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void suspend() {
                TransactionSynchronizationManager.unbindResource(EventiAccountAggiornato.this);
            }

            @Override
            public void resume() {
                TransactionSynchronizationManager.bindResource(EventiAccountAggiornato.this, nuovi);
            }

            @Override
            public void afterCompletion(int stato) {
                TransactionSynchronizationManager.unbindResourceIfPossible(EventiAccountAggiornato.this);
            }
        });
        return nuovi;
    }
}
