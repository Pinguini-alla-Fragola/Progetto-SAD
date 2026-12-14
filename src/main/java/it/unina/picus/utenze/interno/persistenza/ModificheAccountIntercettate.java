package it.unina.picus.utenze.interno.persistenza;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.hibernate.Interceptor;
import org.hibernate.Transaction;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.type.Type;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import it.unina.picus.utenze.interno.applicazione.EventiAccountAggiornato;

/**
 * Trova, in ogni transazione, gli account OPT e operatore di cui cambia qualcosa che i servizi esterni replicano:
 * stato, nome o ruolo dell'account, codice struttura della OPT, tipologia dell'operatore. È un {@link Interceptor} di
 * Hibernate, quindi vale per ogni percorso di scrittura che passa dalle entità, anche quelli aggiunti dopo; le
 * scritture in blocco di {@code AccountRepository} toccano solo credenziali e preferenze, che non entrano nell'evento.
 *
 * <p>Hibernate chiama {@link #beforeTransactionCompletion(Transaction)} dopo l'ultimo flush e prima del commit, sulla
 * stessa connessione: lì si scrivono gli eventi, che quindi esistono solo se la transazione si conferma.</p>
 */
@Component
class ModificheAccountIntercettate implements Interceptor, HibernatePropertiesCustomizer {

    private static final Set<String> CAMPI_ACCOUNT = Set.of("nome", "stato", "ruolo");
    private static final Set<String> CAMPI_PROFILO_OPT = Set.of("codiceStruttura");
    private static final Set<String> CAMPI_PROFILO_OPERATORE = Set.of("tipologia");

    private final EventiAccountAggiornato eventi;

    ModificheAccountIntercettate(@Lazy EventiAccountAggiornato eventi) {
        this.eventi = eventi;
    }

    @Override
    public void customize(Map<String, Object> proprieta) {
        proprieta.put(AvailableSettings.INTERCEPTOR, this);
    }

    @Override
    public boolean onPersist(Object entita, Object id, Object[] stato, String[] proprieta, Type[] tipi) {
        account(entita).ifPresent(eventi::segna);
        return false;
    }

    @Override
    public boolean onFlushDirty(Object entita, Object id, Object[] attuale, Object[] precedente, String[] proprieta,
                                Type[] tipi) {
        Set<String> campi = campi(entita);
        if (!campi.isEmpty() && cambiato(campi, attuale, precedente, proprieta)) {
            account(entita).ifPresent(eventi::segna);
        }
        return false;
    }

    @Override
    public void onRemove(Object entita, Object id, Object[] stato, String[] proprieta, Type[] tipi) {
        account(entita).ifPresent(eventi::segna);
    }

    @Override
    public void beforeTransactionCompletion(Transaction transazione) {
        eventi.pubblicaSegnati();
    }

    private static Optional<UUID> account(Object entita) {
        return switch (entita) {
            case AccountJpa account -> Optional.ofNullable(account.getId());
            case ProfiloOptJpa profilo -> Optional.ofNullable(profilo.getAccountId());
            case ProfiloOperatoreJpa profilo -> Optional.ofNullable(profilo.getAccountId());
            default -> Optional.empty();
        };
    }

    private static Set<String> campi(Object entita) {
        return switch (entita) {
            case AccountJpa ignorato -> CAMPI_ACCOUNT;
            case ProfiloOptJpa ignorato -> CAMPI_PROFILO_OPT;
            case ProfiloOperatoreJpa ignorato -> CAMPI_PROFILO_OPERATORE;
            default -> Set.of();
        };
    }

    /** Senza stato precedente (entità riattaccata) Hibernate non sa cosa è cambiato: si considera cambiato. */
    private static boolean cambiato(Set<String> campi, Object[] attuale, Object[] precedente, String[] proprieta) {
        if (precedente == null) {
            return true;
        }
        for (int i = 0; i < proprieta.length; i++) {
            if (campi.contains(proprieta[i]) && !Objects.equals(attuale[i], precedente[i])) {
                return true;
            }
        }
        return false;
    }
}
