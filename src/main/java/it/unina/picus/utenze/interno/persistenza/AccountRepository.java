package it.unina.picus.utenze.interno.persistenza;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<AccountJpa, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AccountJpa a where a.id = :id")
    Optional<AccountJpa> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Le ricerche per email confrontano {@code lower(email)}, l'espressione dell'indice unico
     * {@code utenze_account_email_key}: i metodi derivati {@code IgnoreCase} userebbero {@code upper} e
     * leggerebbero tutta la tabella.
     */
    @Query("select a from AccountJpa a where lower(a.email) = lower(:email)")
    Optional<AccountJpa> findByEmailIgnoreCase(@Param("email") String email);

    /**
     * Cerca solo l'identificativo, senza caricare l'account nel contesto di persistenza. Serve a chi poi prende il
     * lock con {@link #findByIdForUpdate}: se l'account fosse già caricato, la lettura con lock restituirebbe
     * l'istanza in memoria con lo stato di prima e non quello aggiornato da una revoca o attivazione concorrente.
     */
    @Query("select a.id from AccountJpa a where lower(a.email) = lower(:email)")
    Optional<UUID> findIdByEmailIgnoreCase(@Param("email") String email);

    @Query("select count(a) > 0 from AccountJpa a where lower(a.email) = lower(:email)")
    boolean existsByEmailIgnoreCase(@Param("email") String email);

    List<AccountJpa> findByRuoloAndStato(RuoloUtente ruolo, StatoUtenza stato);

    /**
     * Account revocati in un istante uguale o precedente a quello indicato, con una sola lettura dell'indice parziale
     * {@code ix_utenze_account_revocato_il}.
     *
     * @param limite istante di revoca più recente da includere
     * @return identificativi degli account trovati, eventualmente nessuno
     */
    @Query("select a.id from AccountJpa a where a.revocatoIl is not null and a.revocatoIl <= :limite")
    Set<UUID> findIdRevocatiFinoA(@Param("limite") Instant limite);

    List<AccountJpa> findByRuolo(RuoloUtente ruolo);

    /**
     * Proietta i soli identificativi e nomi degli account richiesti, in qualsiasi stato.
     *
     * @param ids identificativi da cercare
     * @return una proiezione per account trovato
     */
    List<NomeAccount> findNomiByIdIn(Set<UUID> ids);

    /** Proiezione usata per risolvere i nomi negli storici degli altri moduli. */
    interface NomeAccount {

        /** @return identificativo dell'account */
        UUID getId();

        /** @return nome visualizzato dell'account */
        String getNome();
    }

    /**
     * Legge solo nome, ruolo e tema dell'account, i dati della testata delle pagine.
     *
     * @param id identificativo dell'account
     * @return la proiezione, oppure vuoto se l'account non esiste
     */
    Optional<IntestazioneAccount> findIntestazioneById(UUID id);

    /** Proiezione per la testata delle pagine e per il tema dell'account. */
    interface IntestazioneAccount {

        /** @return nome visualizzato dell'account */
        String getNome();

        /** @return ruolo dell'account */
        RuoloUtente getRuolo();

        /** @return tema scelto, il predefinito se l'account non ne ha scelto uno */
        TemaInterfaccia getTema();
    }

    /**
     * Salva il tema scelto con un solo aggiornamento: fra due scelte quasi contemporanee resta l'ultima.
     *
     * @return 1 se l'account esiste, 0 altrimenti
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AccountJpa a set a.tema = :tema where a.id = :id")
    int aggiornaTema(@Param("id") UUID id, @Param("tema") TemaInterfaccia tema);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AccountJpa a set a.passwordHash = :hash, a.versioneCredenziali = a.versioneCredenziali + 1 where a.id = :id")
    int aggiornaHash(@Param("id") UUID id, @Param("hash") String hash);

    /**
     * Aumenta la versione delle credenziali senza toccare la password, solo se è ancora quella attesa: le sessioni
     * aperte con la versione precedente vengono chiuse alla richiesta successiva (come dopo un cambio password).
     * L'aggiornamento blocca la riga dell'account fino alla fine della transazione.
     *
     * @return 1 se l'account esiste e la versione era quella attesa, altrimenti 0
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AccountJpa a set a.versioneCredenziali = a.versioneCredenziali + 1 "
            + "where a.id = :id and a.versioneCredenziali = :attesa")
    int incrementaVersioneCredenzialiSeInvariata(@Param("id") UUID id, @Param("attesa") long attesa);

    /**
     * Sostituisce l'hash solo se è ancora quello che chi aggiorna ha letto e verificato. Serve all'aggiornamento
     * del costo dell'hash al login: se nel frattempo la password è stata cambiata, l'hash nuovo non va sovrascritto
     * con quello della password vecchia.
     *
     * @return 1 se l'hash è stato sostituito, 0 se nel frattempo è cambiato
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AccountJpa a set a.passwordHash = :nuovo where a.id = :id and a.passwordHash = :atteso")
    int aggiornaHashSeInvariato(@Param("id") UUID id, @Param("atteso") String atteso, @Param("nuovo") String nuovo);
}
