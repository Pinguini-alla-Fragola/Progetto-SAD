package it.unina.picus.comunicazioni.interno.persistenza;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.interno.dominio.ArchivioImpostazioneLettura;
import it.unina.picus.comunicazioni.interno.dominio.ImpostazioneLettura;
import it.unina.picus.shared.LetturaConLock;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/** Persistenza JPA dell'impostazione sulla conferma di lettura, sull'unica riga creata dalla migrazione V85. */
@Repository
class ArchivioImpostazioneLetturaJpa implements ArchivioImpostazioneLettura {
    private final EntityManager entityManager;

    ArchivioImpostazioneLetturaJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public ImpostazioneLettura leggi() {
        return entityManager.find(ImpostazioneLetturaJpa.class, ImpostazioneLetturaJpa.RIGA).comeDominio();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Il lock condiviso ({@code for share} in PostgreSQL) è incompatibile con l'aggiornamento della riga, che
     * quindi aspetta il commit della conferma; le conferme concorrenti prendono lo stesso lock senza aspettarsi.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ImpostazioneLettura leggiPerConferma() {
        return LetturaConLock.blocca(entityManager, ImpostazioneLetturaJpa.class, ImpostazioneLetturaJpa.RIGA,
                LockModeType.PESSIMISTIC_READ).orElseThrow().comeDominio();
    }

    @Override
    public boolean aggiorna(boolean confermaAllApertura, long versioneLetta, UUID autoreId, Instant istante) {
        return entityManager.createQuery("""
                update ImpostazioneLetturaJpa i
                set i.confermaAllApertura = :allApertura, i.versioneRecord = i.versioneRecord + 1,
                    i.aggiornataIl = :istante, i.aggiornataDa = :autore
                where i.id = :riga and i.versioneRecord = :versione
                """)
                .setParameter("allApertura", confermaAllApertura)
                .setParameter("istante", istante)
                .setParameter("autore", autoreId)
                .setParameter("riga", ImpostazioneLetturaJpa.RIGA)
                .setParameter("versione", versioneLetta)
                .executeUpdate() == 1;
    }
}
