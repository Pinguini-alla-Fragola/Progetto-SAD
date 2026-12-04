package it.unina.picus.catalogo.interno.persistenza;

import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.catalogo.interno.dominio.OffertaTerritoriale;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.Tuple;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Adattatore JPA della porta {@link OffertaTerritoriale}. */
@Repository
@Transactional(readOnly = true)
class OffertaTerritorialeJpa implements OffertaTerritoriale {
    private final EntityManager entityManager;

    /**
     * Collega l'adattatore alla persistenza del catalogo.
     *
     * @param entityManager gestore delle entità del catalogo
     */
    OffertaTerritorialeJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public List<OffertaOpt> elencoOffertaOpt(UUID optId) {
        return entityManager.createQuery("""
                select o.id.misuraId as misuraId, o.tramiteProfessionista as tramiteProfessionista
                from OffertaOptJpa o where o.id.optId = :optId and o.attiva = true
                order by o.id.misuraId
                """, Tuple.class).setParameter("optId", optId).getResultList().stream()
                .map(riga -> new OffertaOpt(riga.get("misuraId", Long.class),
                        riga.get("tramiteProfessionista", Boolean.class)))
                .toList();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Usa un'unica istruzione: la chiave primaria serializza dichiarazioni concorrenti per la
     * stessa coppia OPT e misura.</p>
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void registraOffertaOpt(UUID optId, long misuraId, boolean tramiteProfessionista) {
        entityManager.createNativeQuery("""
                insert into catalogo_offerte_opt (opt_id, misura_id, tramite_professionista, attiva)
                values (:optId, :misuraId, :tramiteProfessionista, true)
                on conflict (opt_id, misura_id)
                do update set tramite_professionista = excluded.tramite_professionista, attiva = true
                """).setParameter("optId", optId).setParameter("misuraId", misuraId)
                .setParameter("tramiteProfessionista", tramiteProfessionista).executeUpdate();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean ritiraOffertaOpt(UUID optId, long misuraId) {
        return entityManager.createQuery("""
                update OffertaOptJpa o set o.attiva = false
                where o.id.optId = :optId and o.id.misuraId = :misuraId and o.attiva = true
                """).setParameter("optId", optId).setParameter("misuraId", misuraId).executeUpdate() > 0;
    }

    @Override
    public List<UUID> optAttivePerMisura(long misuraId) {
        return entityManager.createQuery("""
                select o.id.optId from OffertaOptJpa o where o.id.misuraId = :misura and o.attiva = true
                """, UUID.class).setParameter("misura", misuraId).getResultList();
    }

    @Override
    public List<String> comuniLimitrofi(String comune) {
        return entityManager.createQuery("""
                select case when a.comuneA = :comune then a.comuneB else a.comuneA end
                from AdiacenzaJpa a where a.comuneA = :comune or a.comuneB = :comune
                """, String.class).setParameter("comune", comune).getResultList();
    }

    @Override
    public boolean bloccaOfferta(UUID optId, long misuraId) {
        var offerta = entityManager.find(OffertaOptJpa.class, new OffertaOptJpa.Chiave(optId, misuraId),
                LockModeType.PESSIMISTIC_READ);
        if (offerta == null) {
            return false;
        }
        entityManager.refresh(offerta, LockModeType.PESSIMISTIC_READ);
        return offerta.attiva();
    }

    @Override
    public boolean bloccaAdiacenza(String primo, String secondo) {
        return !entityManager.createQuery("""
                select a from AdiacenzaJpa a
                where (a.comuneA = :primo and a.comuneB = :secondo)
                   or (a.comuneA = :secondo and a.comuneB = :primo)
                """, AdiacenzaJpa.class).setParameter("primo", primo).setParameter("secondo", secondo)
                .setLockMode(LockModeType.PESSIMISTIC_READ).getResultList().isEmpty();
    }
}
