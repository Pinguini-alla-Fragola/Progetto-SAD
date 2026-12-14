package it.unina.picus.utenze.interno.persistenza;

import java.util.List;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TokenAttivazioneRepository extends TokenMonousoRepository<TokenAttivazioneJpa> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select t from TokenAttivazioneJpa t
             where t.accountId = :accountId
               and t.usatoIl is null
             order by t.id
            """)
    List<TokenAttivazioneJpa> findAttiviByAccountIdForUpdate(@Param("accountId") UUID accountId);
}
