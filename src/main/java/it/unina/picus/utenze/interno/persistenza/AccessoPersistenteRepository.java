package it.unina.picus.utenze.interno.persistenza;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

interface AccessoPersistenteRepository extends JpaRepository<AccessoPersistenteJpa, UUID> {

    /** Il dispositivo con il lock: due ripristini concorrenti dello stesso cookie ruotano il segreto uno alla volta. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AccessoPersistenteJpa a where a.id = :id")
    Optional<AccessoPersistenteJpa> findByIdForUpdate(@Param("id") UUID id);

    boolean existsByIdAndAccountId(UUID id, UUID accountId);

    /**
     * Toglie un dispositivo solo se è dell'account indicato.
     *
     * @return 1 se il dispositivo è stato tolto, altrimenti 0
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AccessoPersistenteJpa a where a.id = :id and a.accountId = :accountId")
    int rimuoviDellAccount(@Param("id") UUID id, @Param("accountId") UUID accountId);

    /** Toglie un dispositivo, se esiste ancora. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AccessoPersistenteJpa a where a.id = :id")
    int rimuovi(@Param("id") UUID id);

    /** Toglie tutti i dispositivi dell'account, per esempio alla revoca. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AccessoPersistenteJpa a where a.accountId = :accountId")
    int rimuoviTuttiDellAccount(@Param("accountId") UUID accountId);

    /** Toglie i dispositivi dell'account scaduti o emessi con credenziali che non valgono più. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            delete from AccessoPersistenteJpa a
             where a.accountId = :accountId
               and (a.scadenza <= :ora or a.versioneCredenziali <> :versione)
            """)
    int rimuoviNonPiuValidi(@Param("accountId") UUID accountId, @Param("versione") long versione,
            @Param("ora") Instant ora);

    /** Toglie i dispositivi scaduti di tutti gli account. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AccessoPersistenteJpa a where a.scadenza <= :ora")
    int rimuoviScaduti(@Param("ora") Instant ora);
}
