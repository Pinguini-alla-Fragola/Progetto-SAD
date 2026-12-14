package it.unina.picus.shared;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

/**
 * Conta le istruzioni SQL preparate da Hibernate durante un'operazione, per verificare che le letture
 * delle viste non crescano con il numero di righe (N+1).
 *
 * <p>Richiede le statistiche di Hibernate attive: le classi le accendono con {@link #accendi} prima di ogni test e
 * le spengono con {@link #spegni} dopo. Accese a runtime e non con una proprietà, non creano un contesto Spring in
 * più e non rallentano gli altri test del contesto comune.</p>
 */
public final class ContatoreQuery {
    private final Statistics statistiche;

    public ContatoreQuery(EntityManagerFactory entityManagerFactory) {
        this.statistiche = statistiche(entityManagerFactory);
        if (!statistiche.isStatisticsEnabled()) {
            throw new IllegalStateException("Statistiche di Hibernate non attive: accenderle con ContatoreQuery.accendi.");
        }
    }

    /** Accende le statistiche di Hibernate del contesto. */
    public static void accendi(EntityManagerFactory entityManagerFactory) {
        statistiche(entityManagerFactory).setStatisticsEnabled(true);
    }

    /** Spegne le statistiche di Hibernate del contesto e ne azzera i contatori. */
    public static void spegni(EntityManagerFactory entityManagerFactory) {
        Statistics statistiche = statistiche(entityManagerFactory);
        statistiche.setStatisticsEnabled(false);
        statistiche.clear();
    }

    private static Statistics statistiche(EntityManagerFactory entityManagerFactory) {
        return entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    /** Operazione da misurare. */
    @FunctionalInterface
    public interface Operazione {
        void esegui() throws Exception;
    }

    /**
     * Esegue l'operazione e restituisce quante istruzioni SQL ha preparato.
     *
     * @param operazione operazione da misurare
     * @return numero di istruzioni preparate
     * @throws Exception se l'operazione fallisce
     */
    public long conta(Operazione operazione) throws Exception {
        statistiche.clear();
        operazione.esegui();
        return statistiche.getPrepareStatementCount();
    }
}
