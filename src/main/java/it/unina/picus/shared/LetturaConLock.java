package it.unina.picus.shared;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.hibernate.Session;
import org.hibernate.engine.spi.EntityKey;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Letture con lock pessimistico che restituiscono lo stato della riga bloccata con una sola query.
 *
 * <p>Su un'entità già presente nel contesto di persistenza {@code find} con lock acquisisce solo il
 * lock e lascia gli attributi letti prima; un {@code refresh} dopo ogni {@code find} costa invece
 * una seconda query anche quando il contesto è vuoto. Qui l'entità già gestita si rilegge con il
 * lock e le altre si caricano con il lock.</p>
 */
public final class LetturaConLock {

    private LetturaConLock() {
    }

    /**
     * Carica l'entità con il lock indicato, rileggendola se il contesto la conteneva già.
     *
     * @param entityManager contesto di persistenza della transazione corrente
     * @param tipo classe dell'entità
     * @param id identificativo dell'entità
     * @param lock lock pessimistico da acquisire
     * @param <T> tipo dell'entità
     * @return entità bloccata e aggiornata, vuota se la riga non esiste
     */
    public static <T> Optional<T> blocca(EntityManager entityManager, Class<T> tipo, Object id, LockModeType lock) {
        if (identificativi(entityManager, tipo).anyMatch(id::equals)) {
            T gestita = entityManager.find(tipo, id);
            entityManager.refresh(gestita, lock);
            return Optional.of(gestita);
        }
        return Optional.ofNullable(entityManager.find(tipo, id, lock));
    }

    /**
     * Identificativi delle entità del tipo già presenti nel contesto. Una query con lock non ne
     * aggiorna gli attributi: vanno rilette con {@link EntityManager#refresh(Object, LockModeType)}.
     *
     * @param entityManager contesto di persistenza della transazione corrente
     * @param tipo classe dell'entità
     * @return identificativi delle entità gestite, letti senza interrogare il database
     */
    public static Set<Object> gestite(EntityManager entityManager, Class<?> tipo) {
        return identificativi(entityManager, tipo).collect(Collectors.toUnmodifiableSet());
    }

    private static Stream<Object> identificativi(EntityManager entityManager, Class<?> tipo) {
        return entityManager.unwrap(Session.class).getStatistics().getEntityKeys().stream()
                .map(EntityKey.class::cast)
                .filter(chiave -> chiave.getEntityName().equals(tipo.getName()))
                .map(EntityKey::getIdentifier);
    }
}
