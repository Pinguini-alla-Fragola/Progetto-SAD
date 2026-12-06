package it.unina.picus.utenze.interno.persistenza;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserHandlePasskeyRepository extends JpaRepository<UserHandlePasskeyJpa, UUID> {

    Optional<UserHandlePasskeyJpa> findByUserHandle(String userHandle);

    /**
     * Assegna lo user handle all'account se non ne ha già uno. È un'unica istruzione atomica: due registrazioni
     * aperte insieme, anche prima della prima passkey, trovano comunque lo stesso valore.
     *
     * @return 1 se l'handle è stato assegnato, 0 se l'account ne aveva già uno
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "insert into utenze_passkey_utente (account_id, user_handle) values (:accountId, :userHandle) "
            + "on conflict (account_id) do nothing", nativeQuery = true)
    int creaSeAssente(@Param("accountId") UUID accountId, @Param("userHandle") String userHandle);
}
