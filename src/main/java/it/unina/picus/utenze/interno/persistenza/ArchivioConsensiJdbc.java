package it.unina.picus.utenze.interno.persistenza;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.interno.dominio.ArchivioConsensi;
import it.unina.picus.utenze.interno.dominio.SceltaConsenso;
import it.unina.picus.utenze.interno.dominio.TipoConsenso;

/** Scelte sui testi in {@code utenze_consensi} (V86), con SQL esplicito: l'ultima scelta è quella con l'id più alto. */
@Repository
class ArchivioConsensiJdbc implements ArchivioConsensi {

    private final JdbcClient jdbc;

    ArchivioConsensiJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void registra(UUID accountId, TipoConsenso tipo, boolean accettato, String versione, Instant istante) {
        jdbc.sql("""
                insert into utenze_consensi (account_id, tipo, accettato, versione, scelto_il)
                values (:account, :tipo, :accettato, :versione, :istante)
                """)
                .param("account", accountId)
                .param("tipo", tipo.name())
                .param("accettato", accettato)
                .param("versione", versione)
                .param("istante", istante.atOffset(ZoneOffset.UTC), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SceltaConsenso> ultima(UUID accountId, TipoConsenso tipo) {
        return jdbc.sql("""
                select tipo, accettato, versione, scelto_il
                  from utenze_consensi
                 where account_id = :account and tipo = :tipo
                 order by id desc
                 fetch first 1 row only
                """)
                .param("account", accountId)
                .param("tipo", tipo.name())
                .query((riga, numero) -> scelta(riga))
                .optional();
    }

    private static SceltaConsenso scelta(ResultSet riga) throws SQLException {
        return new SceltaConsenso(TipoConsenso.valueOf(riga.getString("tipo")), riga.getBoolean("accettato"),
                riga.getString("versione"), riga.getObject("scelto_il", OffsetDateTime.class).toInstant());
    }
}
