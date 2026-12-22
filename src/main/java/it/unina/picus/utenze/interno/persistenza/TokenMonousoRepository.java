package it.unina.picus.utenze.interno.persistenza;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

/**
 * Letture e scritture comuni ai link monouso. L'account del link va bloccato prima del link stesso: è l'ordine dei
 * lock di attivazione, recupero, revoca e cambio dell'email.
 *
 * @param <T> tipo di link
 */
@NoRepositoryBean
public interface TokenMonousoRepository<T extends TokenMonousoJpa> extends JpaRepository<T, UUID> {

    Optional<T> findByTokenHash(String tokenHash);

    /**
     * Cerca solo l'account del link, senza caricare il link nel contesto di persistenza. Serve a chi poi prende il
     * lock con {@link #findByTokenHashForUpdate}: se il link fosse già caricato, la lettura con lock restituirebbe la
     * copia in memoria con lo stato di prima e non quello aggiornato da un uso o da una sostituzione concorrente.
     */
    @Query("select t.accountId from #{#entityName} t where t.tokenHash = :hash")
    Optional<UUID> findAccountIdByTokenHash(@Param("hash") String hash);

    /** Legge il link con il lock di scrittura; l'account va bloccato prima. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from #{#entityName} t where t.tokenHash = :hash")
    Optional<T> findByTokenHashForUpdate(@Param("hash") String hash);

    /** Ordine dell'ultimo link emesso per l'account, 0 se non ce ne sono; da leggere con il lock dell'account. */
    @Query("select coalesce(max(t.ordineEmissione), 0) from #{#entityName} t where t.accountId = :accountId")
    long ultimoOrdineEmissione(@Param("accountId") UUID accountId);

    @Modifying
    @Query("""
            update #{#entityName} t
               set t.usatoIl = :ora
             where t.accountId = :accountId
               and t.usatoIl is null
            """)
    int invalidaTokenAttiviPerAccount(@Param("accountId") UUID accountId, @Param("ora") Instant ora);

    /**
     * Elimina i link scaduti prima del limite, tranne l'ultimo emesso per ogni account: ne restano la data dell'invito,
     * che il Banco vede nell'elenco, e l'ordine da cui parte il prossimo link.
     */
    @Modifying
    @Query("""
            delete from #{#entityName} t
             where t.scadenza < :limite
               and t.ordineEmissione < (select max(u.ordineEmissione) from #{#entityName} u
                                         where u.accountId = t.accountId)
            """)
    int eliminaScadutiPrimaDi(@Param("limite") Instant limite);
}
