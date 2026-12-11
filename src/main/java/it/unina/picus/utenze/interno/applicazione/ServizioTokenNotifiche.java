package it.unina.picus.utenze.interno.applicazione;

import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.DispositiviNotificheApi;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;

/**
 * Token di Firebase dei dispositivi connessi (V81): li registra l'app dopo l'accesso, li legge il lavoro che invia le
 * notifiche. Un token vale finché vale il suo dispositivo: uscita, revoca, cambio delle credenziali e scadenza lo
 * tolgono insieme al dispositivo.
 */
@Service
class ServizioTokenNotifiche implements DispositiviNotificheApi, TokenNotificheDispositivo {

    private final JdbcClient jdbc;
    private final Clock clock;

    ServizioTokenNotifiche(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    @Transactional
    public boolean registra(UUID dispositivoId, UUID accountId, String token) {
        if (token == null || token.isBlank() || token.length() > LUNGHEZZA_MASSIMA) {
            throw new IllegalArgumentException("Token non valido");
        }
        Optional<UUID> dispositivo = jdbc.sql("""
                        select id from utenze_accessi_persistenti where id = :id and account_id = :account for update
                        """)
                .param("id", dispositivoId).param("account", accountId).query(UUID.class).optional();
        if (dispositivo.isEmpty()) {
            return false;
        }
        jdbc.sql("delete from utenze_token_notifiche where token = :token and dispositivo_id <> :id")
                .param("token", token).param("id", dispositivoId).update();
        jdbc.sql("""
                        insert into utenze_token_notifiche (dispositivo_id, token, registrato_il)
                        values (:id, :token, :ora)
                        on conflict (dispositivo_id) do update set token = excluded.token,
                            registrato_il = excluded.registrato_il
                        """)
                .param("id", dispositivoId).param("token", token).param("ora", istante(clock.instant()), Types.TIMESTAMP_WITH_TIMEZONE).update();
        return true;
    }

    @Override
    @Transactional
    public void togli(UUID dispositivoId, UUID accountId) {
        jdbc.sql("""
                        delete from utenze_token_notifiche t
                         using utenze_accessi_persistenti d
                         where t.dispositivo_id = d.id and d.id = :id and d.account_id = :account
                        """)
                .param("id", dispositivoId).param("account", accountId).update();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Destinatario> destinatario(UUID accountId) {
        Instant ora = clock.instant();
        List<Riga> righe = jdbc.sql("""
                        select a.ruolo, t.token
                          from utenze_account a
                          join utenze_accessi_persistenti d on d.account_id = a.id
                          join utenze_token_notifiche t on t.dispositivo_id = d.id
                         where a.id = :account and a.stato = :stato
                           and d.versione_credenziali = a.versione_credenziali and d.scadenza > :ora
                         order by t.registrato_il desc
                        """)
                .param("account", accountId).param("stato", StatoUtenza.ATTIVO.name()).param("ora", istante(ora), Types.TIMESTAMP_WITH_TIMEZONE)
                .query((riga, numero) -> new Riga(RuoloUtente.valueOf(riga.getString("ruolo")),
                        riga.getString("token")))
                .list();
        if (righe.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Destinatario(righe.getFirst().ruolo(), righe.stream().map(Riga::token).toList()));
    }

    @Override
    @Transactional
    public void dimenticaToken(String token) {
        jdbc.sql("delete from utenze_token_notifiche where token = :token").param("token", token).update();
    }

    /** Il driver di PostgreSQL scrive gli istanti come {@link OffsetDateTime}. */
    private static OffsetDateTime istante(Instant istante) {
        return istante.atOffset(ZoneOffset.UTC);
    }

    private record Riga(RuoloUtente ruolo, String token) {}
}
