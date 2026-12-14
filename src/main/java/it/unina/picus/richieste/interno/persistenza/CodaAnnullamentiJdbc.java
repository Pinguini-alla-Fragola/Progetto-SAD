package it.unina.picus.richieste.interno.persistenza;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.richieste.interno.dominio.CodaAnnullamenti;

/** Adattatore PostgreSQL della coda degli annullamenti per revoca, sulla tabella {@code richieste_annullamenti_revoca}. */
@Repository
class CodaAnnullamentiJdbc implements CodaAnnullamenti {
    private final JdbcClient jdbc;

    CodaAnnullamentiJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void accoda(UUID erogatoreId) {
        jdbc.sql("insert into richieste_annullamenti_revoca (erogatore_id) values (?) on conflict do nothing")
                .param(erogatoreId).update();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean prenota(UUID erogatoreId) {
        return jdbc.sql("""
                select erogatore_id from richieste_annullamenti_revoca
                 where erogatore_id = ? for update skip locked
                """).param(erogatoreId).query((rs, numero) -> rs.getObject(1, UUID.class)).optional().isPresent();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void completa(UUID erogatoreId) {
        jdbc.sql("delete from richieste_annullamenti_revoca where erogatore_id = ?").param(erogatoreId).update();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void rinvia(UUID erogatoreId) {
        jdbc.sql("""
                update richieste_annullamenti_revoca
                   set tentativi = tentativi + 1,
                       disponibile_dal = current_timestamp
                           + least(power(2, least(tentativi, 6)), :massima) * interval '1 minute'
                 where erogatore_id = :erogatoreId
                """).param("massima", ATTESA_MASSIMA_MINUTI).param("erogatoreId", erogatoreId).update();
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> dovuti(int limite) {
        return jdbc.sql("""
                select erogatore_id from richieste_annullamenti_revoca
                 where disponibile_dal <= current_timestamp
                 order by disponibile_dal, erogatore_id
                 fetch first ? rows only
                """).param(limite).query((rs, numero) -> rs.getObject(1, UUID.class)).list();
    }
}
