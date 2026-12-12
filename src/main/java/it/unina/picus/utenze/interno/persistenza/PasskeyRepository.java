package it.unina.picus.utenze.interno.persistenza;

import java.time.Instant;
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

    Optional<PasskeyJpa> findByCredentialId(String credentialId);

    /** Una passkey dell'account: quella di un altro account non si trova. */
    Optional<PasskeyJpa> findByIdAndAccountId(UUID id, UUID accountId);

    /**
     * Rimuove la passkey solo se appartiene all'account: una passkey altrui non si cancella né si riconosce.
     *
     * @return 1 se la passkey è stata rimossa, 0 se non esiste o è di un altro account
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PasskeyJpa p where p.id = :id and p.accountId = :accountId")
    int rimuoviDellAccount(@Param("id") UUID id, @Param("accountId") UUID accountId);

    /**
     * Rimuove tutte le passkey di un account, per esempio alla revoca.
     *
     * @return numero di passkey rimosse
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PasskeyJpa p where p.accountId = :accountId")
    int rimuoviTutteDellAccount(@Param("accountId") UUID accountId);

    /**
     * Registra un accesso riuscito aggiornando il contatore delle firme in modo condizionato: la riga cambia solo
     * se il nuovo valore è maggiore di quello salvato, oppure se entrambi sono zero (autenticatori che non
     * contano). Due accessi concorrenti con la stessa passkey non possono quindi far tornare indietro il contatore:
     * il secondo trova il valore già aggiornato e non modifica nulla. Aggiorna anche lo stato di backup (BS) e,
     * se ancora sconosciuta, la possibilità di backup (BE).
     *
     * @return 1 se l'uso è stato registrato, 0 se il contatore non avanza o la passkey non esiste più
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PasskeyJpa p set p.contatoreFirme = :nuovo, p.ultimoUsoIl = :ora, "
            + "p.backupAttivo = :backupAttivo, p.backupIdoneo = coalesce(p.backupIdoneo, :backupIdoneo) "
            + "where p.credentialId = :credentialId "
            + "and (p.contatoreFirme < :nuovo or (p.contatoreFirme = 0 and p.contatoreFirme = :nuovo))")
    int registraUso(@Param("credentialId") String credentialId, @Param("nuovo") long nuovo,
            @Param("ora") Instant ora, @Param("backupIdoneo") boolean backupIdoneo,
            @Param("backupAttivo") boolean backupAttivo);
}
