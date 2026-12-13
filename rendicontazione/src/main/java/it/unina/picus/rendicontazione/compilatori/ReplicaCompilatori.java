package it.unina.picus.rendicontazione.compilatori;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import it.unina.picus.rendicontazione.dominio.Compilatori;
import it.unina.picus.rendicontazione.dominio.TipoScheda;

/**
 * Replica degli account OPT e OPERATORE in {@code compilatori}, aggiornata dagli eventi {@code AccountAggiornato} e
 * dalla fotografia iniziale di Utenze. Ogni riga ricorda la sequenza dell'ultimo evento applicato: un evento con una
 * sequenza uguale o precedente, ripetuto o arrivato fuori ordine, non cambia nulla. Gli omonimi si calcolano qui,
 * con la regola di PICUS: stesso ruolo, qualsiasi stato, stesso nome senza contare le maiuscole, account diverso.
 */
@Repository
class ReplicaCompilatori implements Compilatori {

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock orologio;

    ReplicaCompilatori(NamedParameterJdbcTemplate jdbc, Clock orologio) {
        this.jdbc = jdbc;
        this.orologio = orologio;
    }

    /**
     * Applica la fotografia di un account se è più recente di quella registrata.
     *
     * @param account fotografia completa dell'account
     * @return se la replica è cambiata
     */
    boolean applica(FotografiaAccount account) {
        MapSqlParameterSource parametri = new MapSqlParameterSource()
                .addValue("id", account.accountId())
                .addValue("ruolo", account.ruolo().name())
                .addValue("stato", account.stato().name())
                .addValue("nome", account.nome())
                .addValue("riferimento", account.riferimento())
                .addValue("sequenza", account.sequenza())
                .addValue("adesso", Timestamp.from(orologio.instant()));
        return jdbc.update("""
                insert into compilatori (account_id, ruolo, stato, nome, riferimento, sequenza, aggiornato_il)
                values (:id, :ruolo, :stato, :nome, :riferimento, :sequenza, :adesso)
                on conflict (account_id) do update set ruolo = excluded.ruolo, stato = excluded.stato,
                    nome = excluded.nome, riferimento = excluded.riferimento, sequenza = excluded.sequenza,
                    aggiornato_il = excluded.aggiornato_il
                where compilatori.sequenza < excluded.sequenza
                """, parametri) > 0;
    }

    /** {@return se la fotografia iniziale di Utenze è già stata applicata tutta} */
    boolean fotografiaCaricata() {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from fotografia_compilatori)",
                new MapSqlParameterSource(), Boolean.class));
    }

    /**
     * Registra che la fotografia iniziale è applicata tutta.
     *
     * @param sequenza sequenza degli eventi a cui risale la fotografia
     */
    void fotografiaApplicata(long sequenza) {
        jdbc.update("insert into fotografia_compilatori (id, sequenza, caricata_il) values (1, :sequenza, :adesso)"
                + " on conflict (id) do nothing", new MapSqlParameterSource("sequenza", sequenza)
                        .addValue("adesso", Timestamp.from(orologio.instant())));
    }

    @Override
    public Set<UUID> attivi(TipoScheda tipo) {
        return new HashSet<>(jdbc.queryForList(
                "select account_id from compilatori where ruolo = :ruolo and stato = 'ATTIVO'",
                new MapSqlParameterSource("ruolo", tipo.name()), UUID.class));
    }

    @Override
    public Map<UUID, Nominativo> nominativi(Set<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Nominativo> nominativi = new HashMap<>();
        jdbc.query("""
                select c.account_id, c.nome, c.riferimento, exists (select 1 from compilatori altro
                    where altro.ruolo = c.ruolo and altro.account_id <> c.account_id
                    and lower(altro.nome) = lower(c.nome)) as omonimo
                from compilatori c where c.account_id in (:ids)
                """, new MapSqlParameterSource("ids", List.copyOf(accountIds)), riga -> {
                    nominativi.put(riga.getObject("account_id", UUID.class), new Nominativo(riga.getString("nome"),
                            riga.getString("riferimento"), riga.getBoolean("omonimo")));
                });
        return Map.copyOf(nominativi);
    }
}
