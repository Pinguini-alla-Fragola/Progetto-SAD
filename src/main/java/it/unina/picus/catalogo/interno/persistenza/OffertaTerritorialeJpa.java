package it.unina.picus.catalogo.interno.persistenza;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.catalogo.interno.dominio.OffertaTerritoriale;
import it.unina.picus.shared.LetturaConLock;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** JPA per le entità e JDBC per le offerte con orari, nella stessa transazione. */
@Repository
@Transactional(readOnly = true)
class OffertaTerritorialeJpa implements OffertaTerritoriale {
    private final EntityManager entityManager;
    private final JdbcTemplate jdbc;

    /**
     * Collega l'adattatore alla persistenza del catalogo.
     *
     * @param entityManager gestore delle entità del catalogo
     * @param jdbc lettura congiunta e scrittura in blocco degli orari nella stessa transazione
     */
    OffertaTerritorialeJpa(EntityManager entityManager, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.entityManager = entityManager;
    }

    @Override
    public List<OffertaOpt> elencoOffertaOpt(UUID optId) {
        return jdbc.query("""
                select o.misura_id, o.tramite_professionista, f.giorno, f.inizio, f.fine
                from catalogo_offerte_opt o
                left join catalogo_orari_settimanali f using (opt_id, misura_id)
                where o.opt_id = ? and o.attiva
                order by o.misura_id, f.giorno, f.inizio, f.fine
                """, righe -> {
            var gruppi = new LinkedHashMap<Misura, List<FasciaSettimanale>>();
            while (righe.next()) {
                var misura = new Misura(righe.getLong("misura_id"), righe.getBoolean("tramite_professionista"));
                var fasce = gruppi.computeIfAbsent(misura, chiave -> new ArrayList<>());
                if (righe.getObject("giorno") != null) {
                    fasce.add(new FasciaSettimanale(righe.getInt("giorno"),
                            righe.getObject("inizio", LocalTime.class).toString(),
                            righe.getObject("fine", LocalTime.class).toString()));
                }
            }
            return gruppi.entrySet().stream().map(voce -> voce.getKey().offerta(voce.getValue())).toList();
        }, optId);
    }

    /** La LEFT JOIN conserva anche le misure storiche senza orari. */
    private record Misura(long id, boolean esterna) {
        OffertaOpt offerta(List<FasciaSettimanale> fasce) {
            return new OffertaOpt(id, esterna, fasce);
        }
    }

    /** L'upsert serializza le sostituzioni concorrenti degli orari della stessa coppia OPT e misura. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void registraOffertaOpt(UUID optId, OffertaOpt voce) {
        jdbc.update("""
                insert into catalogo_offerte_opt (opt_id, misura_id, tramite_professionista, attiva)
                values (?, ?, ?, true)
                on conflict (opt_id, misura_id)
                do update set tramite_professionista = excluded.tramite_professionista, attiva = true
                """, optId, voce.misuraId(), voce.tramiteProfessionista());
        jdbc.update("delete from catalogo_orari_settimanali where opt_id = ? and misura_id = ?", optId, voce.misuraId());
        jdbc.batchUpdate("""
                insert into catalogo_orari_settimanali (opt_id, misura_id, giorno, inizio, fine)
                values (?, ?, ?, ?, ?)
                """, voce.fasce().stream().distinct().toList(), 100, (comando, fascia) -> {
            comando.setObject(1, optId);
            comando.setLong(2, voce.misuraId());
            comando.setInt(3, fascia.giorno());
            comando.setObject(4, LocalTime.parse(fascia.inizio()));
            comando.setObject(5, LocalTime.parse(fascia.fine()));
        });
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
        return LetturaConLock.blocca(entityManager, OffertaOptJpa.class, new OffertaOptJpa.Chiave(optId, misuraId),
                        LockModeType.PESSIMISTIC_READ)
                .map(OffertaOptJpa::attiva).orElse(false);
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
