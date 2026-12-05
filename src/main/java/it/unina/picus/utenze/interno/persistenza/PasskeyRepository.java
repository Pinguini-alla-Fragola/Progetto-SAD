package it.unina.picus.utenze.interno.persistenza;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PasskeyRepository extends JpaRepository<PasskeyJpa, UUID> {

    List<PasskeyJpa> findByAccountIdOrderByCreataIlAsc(UUID accountId);

    long countByAccountId(UUID accountId);

    Optional<PasskeyJpa> findFirstByAccountId(UUID accountId);

    Optional<PasskeyJpa> findFirstByUserHandle(String userHandle);

    Optional<PasskeyJpa> findByCredentialId(String credentialId);

    /**
     * Rimuove la passkey solo se appartiene all'account: una passkey altrui non si cancella né si riconosce.
     *
     * @return 1 se la passkey è stata rimossa, 0 se non esiste o è di un altro account
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PasskeyJpa p where p.id = :id and p.accountId = :accountId")
    int rimuoviDellAccount(@Param("id") UUID id, @Param("accountId") UUID accountId);
}
