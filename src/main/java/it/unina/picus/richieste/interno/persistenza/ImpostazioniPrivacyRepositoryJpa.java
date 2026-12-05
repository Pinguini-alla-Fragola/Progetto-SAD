package it.unina.picus.richieste.interno.persistenza;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Repository;

import it.unina.picus.richieste.interno.dominio.ImpostazioniPrivacy;
import it.unina.picus.richieste.interno.dominio.ImpostazioniPrivacyRepository;
import it.unina.picus.shared.LetturaConLock;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/** Persistenza JPA dell'impostazione sulla privacy delle descrizioni, sull'unica riga creata dalla migrazione V51. */
@Repository
public class ImpostazioniPrivacyRepositoryJpa implements ImpostazioniPrivacyRepository {
    private final EntityManager entityManager;

    public ImpostazioniPrivacyRepositoryJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public ImpostazioniPrivacy leggi() {
        return entityManager.find(ImpostazioniPrivacyJpa.class, ImpostazioniPrivacyJpa.RIGA).comeDominio();
    }

    @Override
    public ImpostazioniPrivacy bloccaPerRegistrazione() {
        return LetturaConLock.blocca(entityManager, ImpostazioniPrivacyJpa.class, ImpostazioniPrivacyJpa.RIGA,
                LockModeType.PESSIMISTIC_READ).orElseThrow().comeDominio();
    }

    @Override
    public boolean aggiorna(boolean oscuramentoAttivo, long versioneLetta, UUID autoreId, Instant istante) {
        return entityManager.createQuery("""
                update ImpostazioniPrivacyJpa i
                set i.oscuramentoAttivo = :attivo, i.versioneRecord = i.versioneRecord + 1,
                    i.aggiornataIl = :istante, i.aggiornataDa = :autore
                where i.id = :riga and i.versioneRecord = :versione
                """)
                .setParameter("attivo", oscuramentoAttivo)
                .setParameter("istante", istante)
                .setParameter("autore", autoreId)
                .setParameter("riga", ImpostazioniPrivacyJpa.RIGA)
                .setParameter("versione", versioneLetta)
                .executeUpdate() == 1;
    }
}
