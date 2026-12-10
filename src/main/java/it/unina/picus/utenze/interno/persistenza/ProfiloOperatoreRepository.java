package it.unina.picus.utenze.interno.persistenza;

import java.util.UUID;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.jpa.repository.JpaRepository;

import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

public interface ProfiloOperatoreRepository extends JpaRepository<ProfiloOperatoreJpa, UUID> {
    boolean existsByCodiceFiscale(String codiceFiscale);

    @Query("""
            select p.accountId as accountId, a.nome as nome, p.tipologia as tipologia,
                   p.comuneCodice as comuneCodice, p.centroPicus as centroPicus
            from ProfiloOperatoreJpa p, OperatoreMisuraJpa m, AccountJpa a
            where p.accountId = m.id.accountId and p.accountId = a.id and m.id.misuraId = :misura
              and a.stato = ATTIVO and a.ruolo = OPERATORE
            """)
    List<ProfiloCompatibile> perMisura(@Param("misura") long misuraId);

    @Query("""
            select p.accountId as accountId, a.nome as nome, p.tipologia as tipologia,
                   p.comuneCodice as comuneCodice, p.centroPicus as centroPicus
            from ProfiloOperatoreJpa p, OperatoreMisuraJpa m, AccountJpa a
            where p.accountId = m.id.accountId and p.accountId = a.id and m.id.misuraId = :misura
              and a.stato = ATTIVO and a.ruolo = OPERATORE
              and (p.comuneCodice in :comuni
                   or exists (select 1 from OperatoreComuneJpa c
                              where c.id.accountId = p.accountId and c.id.comuneCodice in :comuni)
                   or (:centri = true and p.centroPicus = true))
            """)
    List<ProfiloCompatibile> perMisuraNeiComuni(@Param("misura") long misuraId,
            @Param("comuni") Set<String> comuni, @Param("centri") boolean includiCentriPicus);

    interface ProfiloCompatibile {
        UUID getAccountId();
        String getNome();
        TipoErogatore getTipologia();
        String getComuneCodice();
        boolean isCentroPicus();
    }
}
