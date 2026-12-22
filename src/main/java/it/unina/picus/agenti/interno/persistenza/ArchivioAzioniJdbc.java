package it.unina.picus.agenti.interno.persistenza;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import it.unina.picus.agenti.interno.applicazione.ArchivioAzioni;
import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.StatoAzione;
import it.unina.picus.agenti.interno.dominio.TipoAzione;
import it.unina.picus.utenze.api.RuoloUtente;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Persistenza JDBC delle azioni degli assistenti, sulla tabella della migrazione V91. */
@Repository
class ArchivioAzioniJdbc implements ArchivioAzioni {

    private static final TypeReference<Map<String, String>> PARAMETRI = new TypeReference<>() {
    };
    private static final String COLONNE = """
            id, account_id, ruolo, collegamento_id, tipo, parametri, creata_il, scade_il, stato, esito_il, esito
            """;

    private final JdbcClient jdbc;
    private final JsonMapper json = JsonMapper.builder().build();

    ArchivioAzioniJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** La chiave dipende dall'account, anche se le due chiamate arrivano da assistenti diversi. */
    @Override
    public void bloccaPreparazione(UUID accountId) {
        jdbc.sql("select 1 from pg_advisory_xact_lock(hashtextextended(:chiave, 0))")
                .param("chiave", "agenti_azioni:" + accountId).query(Integer.class).single();
    }

    @Override
    public void aggiungi(AzionePreparata azione) {
        jdbc.sql("""
                insert into agenti_azioni (id, account_id, ruolo, collegamento_id, tipo, parametri, creata_il,
                    scade_il, stato)
                values (:id, :account, :ruolo, :collegamento, :tipo, :parametri, :creata, :scade, :stato)
                """)
                .param("id", azione.id())
                .param("account", azione.accountId())
                .param("ruolo", azione.ruolo().name())
                .param("collegamento", azione.collegamentoId())
                .param("tipo", azione.tipo().name())
                .param("parametri", json.writeValueAsString(azione.parametri()))
                .param("creata", tempo(azione.creataIl()))
                .param("scade", tempo(azione.scadeIl()))
                .param("stato", azione.stato().name())
                .update();
    }

    @Override
    public Optional<AzionePreparata> azione(UUID id) {
        return jdbc.sql("select " + COLONNE + " from agenti_azioni where id = :id")
                .param("id", id).query(this::leggi).optional();
    }

    @Override
    public List<AzionePreparata> inAttesaDi(UUID accountId, Instant adesso) {
        return jdbc.sql("""
                select a.id, a.account_id, a.ruolo, a.collegamento_id, a.tipo, a.parametri, a.creata_il, a.scade_il,
                    a.stato, a.esito_il, a.esito
                from agenti_azioni a join agenti_collegamenti c on c.id = a.collegamento_id
                where a.account_id = :account and a.stato = 'IN_ATTESA' and a.scade_il > :adesso
                    and c.revocato_il is null
                order by a.creata_il desc
                """)
                .param("account", accountId).param("adesso", tempo(adesso)).query(this::leggi).list();
    }

    /**
     * Rilegge l'interruttore nella stessa istruzione che riserva l'azione. Il blocco condiviso sul ruolo
     * consente altre conferme e impedisce uno spegnimento tra la verifica e il commit dell'effetto.
     */
    @Override
    public boolean avvia(UUID id, UUID accountId, RuoloUtente ruolo, String host, Instant adesso) {
        return jdbc.sql("""
                update agenti_azioni a set stato = 'IN_CORSO'
                where a.id = :id and a.account_id = :account and a.ruolo = :ruolo and a.stato = 'IN_ATTESA'
                    and a.scade_il > :adesso
                    and exists (select 1 from agenti_ruoli r
                        where r.ruolo = a.ruolo and r.attivi for share)
                    and exists (select 1 from agenti_client_ammessi d
                        where d.host = :host and d.attivo for share)
                    and exists (select 1 from agenti_collegamenti c
                        where c.id = a.collegamento_id and c.revocato_il is null)
                """)
                .param("id", id).param("account", accountId).param("ruolo", ruolo.name())
                .param("host", host).param("adesso", tempo(adesso)).update() == 1;
    }

    @Override
    public void concludi(UUID id, StatoAzione stato, String esito, Instant istante) {
        int modificate = jdbc.sql("""
                update agenti_azioni set stato = :stato, esito = :esito, esito_il = :istante
                where id = :id and stato = 'IN_CORSO'
                """)
                .param("stato", stato.name()).param("esito", esito).param("istante", tempo(istante)).param("id", id)
                .update();
        if (modificate != 1) {
            throw new IllegalStateException("L'azione non è in corso");
        }
    }

    @Override
    public boolean respingi(UUID id, String esito, Instant istante) {
        return jdbc.sql("""
                update agenti_azioni set stato = 'NON_RIUSCITA', esito = :esito, esito_il = :istante
                where id = :id and stato = 'IN_ATTESA'
                """)
                .param("id", id).param("esito", esito).param("istante", tempo(istante)).update() == 1;
    }

    @Override
    public boolean annulla(UUID id, UUID accountId, String esito, Instant istante) {
        return jdbc.sql("""
                update agenti_azioni set stato = 'ANNULLATA', esito = :esito, esito_il = :istante
                where id = :id and account_id = :account and stato = 'IN_ATTESA'
                """)
                .param("esito", esito).param("istante", tempo(istante)).param("id", id).param("account", accountId)
                .update() == 1;
    }

    @Override
    public int eliminaPrimaDi(Instant limite, int lotto) {
        return jdbc.sql("""
                delete from agenti_azioni where id in (
                    select id from agenti_azioni where creata_il < :limite order by creata_il limit :lotto)
                """)
                .param("limite", tempo(limite)).param("lotto", lotto).update();
    }

    private AzionePreparata leggi(ResultSet rs, int riga) throws SQLException {
        return new AzionePreparata(rs.getObject("id", UUID.class), rs.getObject("account_id", UUID.class),
                RuoloUtente.valueOf(rs.getString("ruolo")), rs.getString("collegamento_id"),
                TipoAzione.valueOf(rs.getString("tipo")), json.readValue(rs.getString("parametri"), PARAMETRI),
                istante(rs, "creata_il"), istante(rs, "scade_il"), StatoAzione.valueOf(rs.getString("stato")),
                istante(rs, "esito_il"), rs.getString("esito"));
    }

    private static Instant istante(ResultSet rs, String colonna) throws SQLException {
        OffsetDateTime valore = rs.getObject(colonna, OffsetDateTime.class);
        return valore == null ? null : valore.toInstant();
    }

    /** Converte in UTC gli istanti obbligatori dei comandi e dei filtri temporali. */
    private static OffsetDateTime tempo(Instant istante) {
        return istante.atOffset(ZoneOffset.UTC);
    }
}
