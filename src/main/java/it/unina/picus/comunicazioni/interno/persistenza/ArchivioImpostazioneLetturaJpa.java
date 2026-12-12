package it.unina.picus.comunicazioni.interno.persistenza;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Repository;

import it.unina.picus.comunicazioni.interno.dominio.ArchivioImpostazioneLettura;
import it.unina.picus.comunicazioni.interno.dominio.ImpostazioneLettura;

import jakarta.persistence.EntityManager;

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
