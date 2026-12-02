package it.unina.picus.shared;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

/**
 * Conta le istruzioni SQL preparate da Hibernate durante un'operazione, per verificare che le letture
 * delle viste non crescano con il numero di righe (N+1). Richiede
 * {@code spring.jpa.properties.hibernate.generate_statistics=true} nel contesto di prova.
 */
public final class ContatoreQuery {
    private final Statistics statistiche;

    public ContatoreQuery(EntityManagerFactory entityManagerFactory) {
        this.statistiche = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        if (!statistiche.isStatisticsEnabled()) {
            throw new IllegalStateException("Statistiche di Hibernate non attive nel contesto di prova.");
        }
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
