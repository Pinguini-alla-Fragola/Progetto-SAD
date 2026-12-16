package it.unina.picus.utenze.interno.persistenza;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface OperatoreMisuraRepository extends JpaRepository<OperatoreMisuraJpa, OperatoreMisuraJpa.Chiave> {

    /** Misure di tutti gli operatori attivi o in attesa, lette in una volta per l'intero CSV. */
    @Query("""
            select m.id.accountId, m.id.misuraId
            from OperatoreMisuraJpa m join AccountJpa a on a.id = m.id.accountId
            where a.ruolo = OPERATORE and a.stato in (ATTIVO, IN_ATTESA_DI_ATTIVAZIONE)
            """)
    List<MisuraOperatore> diOperatoriEsportabili();

    @Query("select m.id.accountId, m.id.misuraId from OperatoreMisuraJpa m where m.id.accountId = :account")
    List<MisuraOperatore> diOperatore(@Param("account") UUID accountId);

    /** Misura erogabile da un operatore. */
    record MisuraOperatore(UUID accountId, long misuraId) {}
}
