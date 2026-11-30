package it.unina.picus.richieste.interno.persistenza;

import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Autore;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.PropostaAppuntamento;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Stato;
import it.unina.picus.richieste.interno.dominio.PropostaRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class PropostaRepositoryJdbc implements PropostaRepository {
    private static final RowMapper<PropostaAppuntamento> RIGA = (rs, indice) -> new PropostaAppuntamento(
            rs.getObject("id", UUID.class), Autore.valueOf(rs.getString("autore")),
            Modalita.valueOf(rs.getString("modalita")), rs.getObject("data_ora", OffsetDateTime.class).toInstant(),
            rs.getString("luogo"), rs.getString("link"), rs.getString("note"),
            Stato.valueOf(rs.getString("stato")), rs.getObject("creata_il", OffsetDateTime.class).toInstant());

    private final JdbcClient jdbc;

    PropostaRepositoryJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<PropostaAppuntamento> elenco(UUID richiestaId) {
        return jdbc.sql("""
                select * from richieste_proposte_appuntamento where richiesta_id = :richiesta
                order by ordine
                """).param("richiesta", richiestaId).query(RIGA).list();
    }

    @Override
    public Optional<PropostaAppuntamento> corrente(UUID richiestaId) {
        return jdbc.sql("""
                select * from richieste_proposte_appuntamento
                where richiesta_id = :richiesta and stato in ('ATTIVA', 'ACCETTATA')
                """).param("richiesta", richiestaId).query(RIGA).optional();
    }

    @Override
    public void registra(UUID richiestaId, PropostaAppuntamento proposta) {
        jdbc.sql("""
                insert into richieste_proposte_appuntamento
                    (id, richiesta_id, autore, modalita, data_ora, luogo, link, note, stato, creata_il)
                values (:id, :richiesta, :autore, :modalita, :dataOra, :luogo, :link, :note, :stato, :creata)
                """).param("id", proposta.id()).param("richiesta", richiestaId)
                .param("autore", proposta.autore().name()).param("modalita", proposta.modalita().name())
                .param("dataOra", proposta.dataOra().atOffset(ZoneOffset.UTC)).param("luogo", proposta.luogo())
                .param("link", proposta.link()).param("note", proposta.note()).param("stato", proposta.stato().name())
                .param("creata", proposta.creataIl().atOffset(ZoneOffset.UTC)).update();
    }

    @Override
    public void aggiornaStato(UUID propostaId, Stato stato) {
        jdbc.sql("update richieste_proposte_appuntamento set stato = :stato where id = :id")
                .param("stato", stato.name()).param("id", propostaId).update();
    }
}
