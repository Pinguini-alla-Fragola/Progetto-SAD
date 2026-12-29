package it.unina.picus.utenze.interno.persistenza;

import java.sql.Types;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.interno.dominio.ArchivioConsensi;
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
}
