package it.unina.picus.utenze.interno.persistenza;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OperatoreComuneRepository extends JpaRepository<OperatoreComuneJpa, OperatoreComuneJpa.Chiave> {

    @Query("select c from OperatoreComuneJpa c where c.id.accountId in :accounts")
    List<OperatoreComuneJpa> diOperatori(@Param("accounts") Collection<UUID> accountIds);
}
