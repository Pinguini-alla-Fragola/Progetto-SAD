package it.unina.picus.catalogo.interno.persistenza;

import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Fascia;
import it.unina.picus.catalogo.interno.dominio.FasceOfferta;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Adattatore JPA della porta {@link FasceOfferta}. */
@Repository
@Transactional(readOnly = true)
class FasceOffertaJpa implements FasceOfferta {
    /** Fasce della OPT con offerta corrente e misura attiva: le altre restano salvate ma non si consultano. */
    private static final String CORRENTI = """
            select f from FasciaJpa f
            join OffertaOptJpa o on o.id.optId = f.optId and o.id.misuraId = f.misuraId
            join MisuraJpa m on m.id = f.misuraId
            where f.optId = :optId and o.attiva = true and m.attiva = true
            """;
    private static final String ORDINE = " order by f.misuraId, f.oraInizio, f.oraFine, f.id";

    private final EntityManager entityManager;

    /**
     * Collega l'adattatore alla persistenza del catalogo.
     *
     * @param entityManager gestore delle entità del catalogo
     */
    FasceOffertaJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public List<Fascia> elencoPerOpt(UUID optId) {
        return entityManager.createQuery(CORRENTI + ORDINE, FasciaJpa.class)
                .setParameter("optId", optId).getResultList().stream().map(FasciaJpa::fascia).toList();
    }

    @Override
    public List<Fascia> elencoPerMisura(UUID optId, long misuraId) {
        return entityManager.createQuery(CORRENTI + " and f.misuraId = :misuraId" + ORDINE, FasciaJpa.class)
                .setParameter("optId", optId).setParameter("misuraId", misuraId)
                .getResultList().stream().map(FasciaJpa::fascia).toList();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Fascia aggiungi(UUID optId, long misuraId, DatiFascia dati) {
        FasciaJpa fascia = FasciaJpa.nuova(optId, misuraId, dati);
        entityManager.persist(fascia);
        return fascia.fascia();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean aggiorna(UUID optId, long misuraId, long fasciaId, DatiFascia dati) {
        Optional<FasciaJpa> fascia = Optional.ofNullable(entityManager.find(FasciaJpa.class, fasciaId))
                .filter(trovata -> trovata.appartieneA(optId, misuraId));
        fascia.ifPresent(trovata -> trovata.aggiorna(dati));
        return fascia.isPresent();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean rimuovi(UUID optId, long misuraId, long fasciaId) {
        return entityManager.createQuery("""
                delete from FasciaJpa f where f.id = :id and f.optId = :optId and f.misuraId = :misuraId
                """).setParameter("id", fasciaId).setParameter("optId", optId).setParameter("misuraId", misuraId)
                .executeUpdate() > 0;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void rimuoviPerOfferta(UUID optId, long misuraId) {
        entityManager.createQuery("delete from FasciaJpa f where f.optId = :optId and f.misuraId = :misuraId")
                .setParameter("optId", optId).setParameter("misuraId", misuraId).executeUpdate();
    }
}
