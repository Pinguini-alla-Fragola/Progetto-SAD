package it.unina.picus.utenze.interno.persistenza;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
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

    /** Il lock condiviso è sull'account, che l'esclusione blocca prima di aggiungere la sua scelta. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean destinatarioAttivoBloccato(UUID accountId) {
        return jdbc.sql("""
                select a.id
                  from utenze_account a
                 where a.id = :account and a.stato = :attivo and a.ruolo in (:ruoli)
                   for share
                """)
                .param("account", accountId)
                .param("attivo", StatoUtenza.ATTIVO.name())
                .param("ruoli", List.of(RuoloUtente.OPT.name(), RuoloUtente.OPERATORE.name()))
                .query(UUID.class)
                .optional()
                .isPresent();
    }

    /** Senza scelte sulla misurazione un account attivo è misurabile, come in {@code misurazioneConsentita}. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int misurabili(Set<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return 0;
        }
        return jdbc.sql("""
                select count(*)
                  from utenze_account a
                 where a.id in (:account) and a.stato = :attivo and a.ruolo in (:ruoli)
                   and coalesce((select c.accettato
                                   from utenze_consensi c
                                  where c.account_id = a.id and c.tipo = :tipo
                                  order by c.id desc
                                  fetch first 1 row only), true)
                """)
                .param("account", accountIds)
                .param("attivo", StatoUtenza.ATTIVO.name())
                .param("ruoli", List.of(RuoloUtente.OPT.name(), RuoloUtente.OPERATORE.name()))
                .param("tipo", TipoConsenso.MISURAZIONE_APERTURE.name())
                .query(Integer.class)
                .single();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void bloccaAccount(UUID accountId) {
        jdbc.sql("select id from utenze_account where id = :account for no key update")
                .param("account", accountId)
                .query(UUID.class)
                .optional();
    }

    private static SceltaConsenso scelta(ResultSet riga) throws SQLException {
        return new SceltaConsenso(TipoConsenso.valueOf(riga.getString("tipo")), riga.getBoolean("accettato"),
                riga.getString("versione"), riga.getObject("scelto_il", OffsetDateTime.class).toInstant());
    }
}
